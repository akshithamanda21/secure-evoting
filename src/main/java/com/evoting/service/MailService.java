package com.evoting.service;

import com.evoting.model.Block;
import com.evoting.model.Election;
import com.evoting.model.Voter;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Sends the application's e-mails (one-time passwords and vote confirmations) through the SMTP server
 * configured by the spring.mail.* properties.
 * <p>
 * While no SMTP account is configured the messages are written to the application log instead, so that
 * the project can still be demonstrated on a computer without e-mail access.
 */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm:ss", Locale.ENGLISH);

    private final JavaMailSender sender;
    private final boolean smtpEnabled;
    private final String from;
    private final ExecutorService background = Executors.newSingleThreadExecutor();

    public MailService(JavaMailSender sender,
                       @Value("${spring.mail.username:}") String username,
                       @Value("${spring.mail.properties.mail.smtp.auth:true}") boolean smtpAuth,
                       @Value("${evoting.mail.from:}") String from) {
        this.sender = sender;
        this.smtpEnabled = !username.isBlank() || !smtpAuth;
        this.from = !from.isBlank() ? from : !username.isBlank() ? username : "no-reply@securevote.local";
        if (!smtpEnabled) {
            log.warn("SMTP is not configured (MAIL_USERNAME is empty). E-mails, including OTP codes, "
                    + "will only be printed in this log. See README.md, section 'E-mail (SMTP) setup'.");
        }
    }

    public boolean isSmtpEnabled() {
        return smtpEnabled;
    }

    /** Sends immediately. @return false if the SMTP server could not be reached or rejected the message */
    public boolean send(String to, String subject, String text) {
        if (!smtpEnabled) {
            log.info("[E-MAIL not sent, SMTP not configured]\nTo: {}\nSubject: {}\n\n{}", to, subject, text);
            return true;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            sender.send(message);
            return true;
        } catch (MailException e) {
            log.error("Could not send e-mail '{}': {}", subject, e.getMessage());
            return false;
        }
    }

    /** Sends in the background so that the web request does not wait for the SMTP server. */
    public void sendLater(String to, String subject, String text) {
        background.execute(() -> send(to, subject, text));
    }

    /** "Voting successful" message. It deliberately never mentions the chosen candidate (ballot secrecy). */
    public void sendVoteConfirmation(Voter voter, Election election, Block block) {
        sendLater(voter.getEmail(), "SecureVote: your vote was cast successfully",
                "Dear " + voter.getFullName() + ",\n\n"
                        + "Voting successful! Your vote has been recorded on the blockchain.\n\n"
                        + "Election       : " + election.getTitle() + "\n"
                        + "Voter ID       : " + voter.getVoterCode() + "\n"
                        + "Recorded at    : " + TIME.format(block.getTime()) + "\n"
                        + "Block number   : #" + block.getBlockIndex() + "\n"
                        + "Transaction ID : " + block.getBlockHash() + "\n\n"
                        + "You can verify the transaction ID on the Public Ledger page.\n"
                        + "For ballot secrecy this message does not include the candidate you selected.\n\n"
                        + "If you did not cast this vote, contact the election authority immediately.\n\n"
                        + "SecureVote");
    }

    @PreDestroy
    void shutdown() throws InterruptedException {
        background.shutdown();
        if (!background.awaitTermination(10, TimeUnit.SECONDS)) background.shutdownNow();
    }
}
