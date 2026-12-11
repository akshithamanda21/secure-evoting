package com.evoting.service;

import com.evoting.model.Voter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * One-time password (OTP) module: 6-digit codes sent by e-mail for login and for password reset.
 * <p>
 * A code expires after a few minutes, works only once and is discarded after too many wrong attempts.
 * Requests are limited so that the mailbox cannot be flooded and codes cannot be guessed by asking for
 * new ones. Only a keyed hash of each code is kept, in memory (a restart simply requires a new code).
 */
@Service
public class OtpService {

    public enum Purpose { LOGIN, PASSWORD_RESET }

    public enum SendResult { SENT, TOO_SOON, LIMIT_REACHED, MAIL_FAILED }

    public enum VerifyResult { OK, WRONG, EXPIRED, TOO_MANY_ATTEMPTS }

    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_SENDS_PER_WINDOW = 5;
    private static final Duration SEND_WINDOW = Duration.ofMinutes(15);

    private static final class Entry {
        String codeHash;
        Instant expiresAt;
        int attempts;
        final Deque<Instant> sentAt = new ArrayDeque<>();
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock = Clock.systemUTC();
    private final CryptoService crypto;
    private final MailService mail;
    private final int validMinutes;
    private final Duration resendDelay;

    public OtpService(CryptoService crypto, MailService mail,
                      @Value("${evoting.otp.valid-minutes}") int validMinutes,
                      @Value("${evoting.otp.resend-seconds}") int resendSeconds) {
        this.crypto = crypto;
        this.mail = mail;
        this.validMinutes = validMinutes;
        this.resendDelay = Duration.ofSeconds(resendSeconds);
    }

    public int getValidMinutes() {
        return validMinutes;
    }

    /**
     * Creates a new code and e-mails it to the voter; any earlier code stops working.
     *
     * @param wait true to wait for the SMTP server and report failures, false to send in the background
     */
    public SendResult send(Voter voter, Purpose purpose, boolean wait) {
        String key = key(voter, purpose);
        String code;
        synchronized (this) {
            Instant now = clock.instant();
            Entry entry = entries.computeIfAbsent(key, k -> new Entry());
            entry.sentAt.removeIf(t -> t.isBefore(now.minus(SEND_WINDOW)));
            if (!entry.sentAt.isEmpty() && now.isBefore(entry.sentAt.getLast().plus(resendDelay))) {
                return SendResult.TOO_SOON;
            }
            if (entry.sentAt.size() >= MAX_SENDS_PER_WINDOW) return SendResult.LIMIT_REACHED;
            code = String.format("%06d", random.nextInt(1_000_000));
            entry.codeHash = hash(key, code);
            entry.expiresAt = now.plus(Duration.ofMinutes(validMinutes));
            entry.attempts = 0;
            entry.sentAt.add(now);
        }

        String action = purpose == Purpose.LOGIN ? "log in" : "reset your password";
        String subject = "SecureVote: your OTP to " + action;
        String text = "Dear " + voter.getFullName() + ",\n\n"
                + "Your one-time password (OTP) to " + action + " is: " + code + "\n\n"
                + "It is valid for " + validMinutes + " minutes and can be used only once.\n"
                + "Never share it with anyone. If you did not request it, you can ignore this message "
                + "and consider changing your password.\n\n"
                + "SecureVote";
        if (!wait) {
            mail.sendLater(voter.getEmail(), subject, text);
            return SendResult.SENT;
        }
        if (mail.send(voter.getEmail(), subject, text)) return SendResult.SENT;
        synchronized (this) {
            // Nothing arrived, so the voter may retry at once
            Entry entry = entries.get(key);
            if (entry != null) {
                entry.codeHash = null;
                entry.sentAt.pollLast();
            }
        }
        return SendResult.MAIL_FAILED;
    }

    public synchronized VerifyResult verify(Voter voter, Purpose purpose, String code) {
        String key = key(voter, purpose);
        Entry entry = entries.get(key);
        if (entry == null || entry.codeHash == null || clock.instant().isAfter(entry.expiresAt)) {
            return VerifyResult.EXPIRED;
        }
        boolean matches = code != null
                && MessageDigest.isEqual(entry.codeHash.getBytes(UTF_8), hash(key, code.trim()).getBytes(UTF_8));
        if (matches) {
            entry.codeHash = null;
            return VerifyResult.OK;
        }
        if (++entry.attempts >= MAX_ATTEMPTS) {
            entry.codeHash = null;
            return VerifyResult.TOO_MANY_ATTEMPTS;
        }
        return VerifyResult.WRONG;
    }

    private static String key(Voter voter, Purpose purpose) {
        return purpose + ":" + voter.getId();
    }

    private String hash(String key, String code) {
        return crypto.hmac("otp|" + key + "|" + code);
    }
}
