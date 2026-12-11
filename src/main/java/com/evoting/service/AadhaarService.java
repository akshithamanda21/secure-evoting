package com.evoting.service;

import com.evoting.model.AadhaarRecord;
import com.evoting.model.Block;
import com.evoting.model.Voter;
import com.evoting.repository.AadhaarRecordRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Locale;

/**
 * Aadhaar verification.
 * <p>
 * The real UIDAI service is only open to licensed agencies, so the project keeps its own Aadhaar registry
 * table (managed by the admin). The details a voter enters are verified against that registry at
 * registration and again at every login, and each successful registration check is written to the
 * blockchain as an identity transaction.
 */
@Service
public class AadhaarService {

    /** Outcome of an Aadhaar check. */
    public record Result(boolean verified, String message) {
        static Result ok(String message) { return new Result(true, message); }
        static Result fail(String message) { return new Result(false, message); }
    }

    private final AadhaarRecordRepository registry;
    private final BlockchainService blockchain;
    private final VotingService votingService;
    private final CryptoService crypto;

    public AadhaarService(AadhaarRecordRepository registry, BlockchainService blockchain,
                          VotingService votingService, CryptoService crypto) {
        this.registry = registry;
        this.blockchain = blockchain;
        this.votingService = votingService;
        this.crypto = crypto;
    }

    /** Removes spaces and dashes, so "1234 5678 9012" is accepted. */
    public static String normalizeNumber(String number) {
        return number == null ? "" : number.replaceAll("[\\s-]", "");
    }

    public static boolean isWellFormed(String number) {
        return number != null && number.matches("\\d{12}");
    }

    /** Verifies the details provided by the voter against the Aadhaar registry record. */
    public Result verify(String aadhaarNumber, String fullName, LocalDate dateOfBirth, String phone) {
        if (!isWellFormed(aadhaarNumber)) return Result.fail("Aadhaar number must be 12 digits.");
        AadhaarRecord record = registry.findByAadhaarNumber(aadhaarNumber).orElse(null);
        if (record == null) {
            return Result.fail("Aadhaar verification failed: this Aadhaar number was not found in the Aadhaar registry.");
        }
        if (!sameName(record.getFullName(), fullName)) {
            return Result.fail("Aadhaar verification failed: the name does not match the Aadhaar record.");
        }
        if (dateOfBirth == null || !record.getDateOfBirth().equals(dateOfBirth)) {
            return Result.fail("Aadhaar verification failed: the date of birth does not match the Aadhaar record.");
        }
        if (phone == null || !record.getPhone().equals(phone.trim())) {
            return Result.fail("Aadhaar verification failed: the mobile number does not match the one linked to this Aadhaar.");
        }
        return Result.ok("Aadhaar verified. Your details match the Aadhaar record.");
    }

    /** Login check: the voter's Aadhaar must still be present in the registry and match their details. */
    public boolean isVerifiedForLogin(Voter voter) {
        return registry.findByAadhaarNumber(voter.getNationalId())
                .filter(r -> sameName(r.getFullName(), voter.getFullName())
                        && r.getDateOfBirth().equals(voter.getDateOfBirth()))
                .isPresent();
    }

    /**
     * Writes a successful Aadhaar verification to the blockchain. The block holds no readable identity
     * data: only a keyed token of the Aadhaar number, an encrypted record and an integrity tag.
     */
    public Block recordOnBlockchain(Voter voter) {
        String token = crypto.hmac("aadhaar|" + voter.getNationalId());
        String encrypted = crypto.encrypt("AADHAAR_VERIFIED:" + voter.getVoterCode() + ":" + System.currentTimeMillis());
        String tag = crypto.hmac("aadhaar-verified|" + voter.getNationalId() + "|" + voter.getVoterCode());
        // Same lock as vote casting, so blocks are appended one at a time
        synchronized (votingService) {
            return blockchain.addIdentityBlock(token, encrypted, tag);
        }
    }

    private static boolean sameName(String a, String b) {
        return a != null && b != null && canonical(a).equals(canonical(b));
    }

    private static String canonical(String name) {
        return name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
