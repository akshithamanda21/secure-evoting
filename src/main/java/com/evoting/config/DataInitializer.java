package com.evoting.config;

import com.evoting.model.AadhaarRecord;
import com.evoting.model.Admin;
import com.evoting.model.Voter;
import com.evoting.repository.AadhaarRecordRepository;
import com.evoting.repository.AdminRepository;
import com.evoting.repository.VoterRepository;
import com.evoting.service.BlockchainService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/** Creates the default admin account, the genesis block and the sample Aadhaar registry on first start. */
@Component
public class DataInitializer implements CommandLineRunner {

    private final AdminRepository adminRepository;
    private final VoterRepository voterRepository;
    private final AadhaarRecordRepository aadhaarRegistry;
    private final PasswordEncoder passwordEncoder;
    private final BlockchainService blockchain;
    private final String adminUsername;
    private final String adminPassword;

    public DataInitializer(AdminRepository adminRepository, VoterRepository voterRepository,
                           AadhaarRecordRepository aadhaarRegistry, PasswordEncoder passwordEncoder,
                           BlockchainService blockchain,
                           @Value("${evoting.admin.username}") String adminUsername,
                           @Value("${evoting.admin.password}") String adminPassword) {
        this.adminRepository = adminRepository;
        this.voterRepository = voterRepository;
        this.aadhaarRegistry = aadhaarRegistry;
        this.passwordEncoder = passwordEncoder;
        this.blockchain = blockchain;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(String... args) {
        if (adminRepository.count() == 0) {
            Admin admin = new Admin();
            admin.setUsername(adminUsername);
            admin.setPasswordHash(passwordEncoder.encode(adminPassword));
            admin.setFullName("Election Authority");
            adminRepository.save(admin);
        }
        blockchain.ensureGenesisBlock();
        initAadhaarRegistry();
    }

    private void initAadhaarRegistry() {
        // Sample (fictitious) residents so that registration can be demonstrated straight away
        if (aadhaarRegistry.count() == 0) {
            aadhaarRegistry.saveAll(List.of(
                    new AadhaarRecord("234567890123", "Akshitha Reddy", LocalDate.of(2003, 5, 14), "9876543210", "Hyderabad, Telangana"),
                    new AadhaarRecord("345678901234", "Rahul Sharma", LocalDate.of(2002, 11, 2), "9876543211", "Warangal, Telangana"),
                    new AadhaarRecord("456789012345", "Priya Nair", LocalDate.of(2001, 8, 23), "9876543212", "Vijayawada, Andhra Pradesh"),
                    new AadhaarRecord("567890123456", "Arjun Kumar", LocalDate.of(2000, 1, 30), "9876543213", "Karimnagar, Telangana"),
                    new AadhaarRecord("678901234567", "Sneha Patel", LocalDate.of(2004, 3, 9), "9876543214", "Nizamabad, Telangana")));
        }
        // Voters who registered before Aadhaar verification existed keep working: their details are
        // imported into the registry once, so they can log in with their Aadhaar number.
        for (Voter voter : voterRepository.findAll()) {
            if (!aadhaarRegistry.existsByAadhaarNumber(voter.getNationalId())) {
                aadhaarRegistry.save(new AadhaarRecord(voter.getNationalId(), voter.getFullName(),
                        voter.getDateOfBirth(), voter.getPhone(), voter.getAddress()));
            }
        }
    }
}
