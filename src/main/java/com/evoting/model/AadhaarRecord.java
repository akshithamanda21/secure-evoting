package com.evoting.model;

import jakarta.persistence.*;

import java.time.LocalDate;

/**
 * One resident in the simulated Aadhaar (UIDAI) registry. Voter details entered at registration
 * are verified against this record.
 */
@Entity
@Table(name = "aadhaar_registry")
public class AadhaarRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 12)
    private String aadhaarNumber;

    @Column(nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false)
    private LocalDate dateOfBirth;

    /** Mobile number linked to the Aadhaar. */
    @Column(nullable = false, length = 15)
    private String phone;

    @Column(length = 255)
    private String address;

    public AadhaarRecord() { }

    public AadhaarRecord(String aadhaarNumber, String fullName, LocalDate dateOfBirth, String phone, String address) {
        this.aadhaarNumber = aadhaarNumber;
        this.fullName = fullName;
        this.dateOfBirth = dateOfBirth;
        this.phone = phone;
        this.address = address;
    }

    /** Aadhaar number with only the last four digits visible. */
    public String getMaskedNumber() {
        return "XXXX XXXX " + aadhaarNumber.substring(aadhaarNumber.length() - 4);
    }

    public Long getId() { return id; }
    public String getAadhaarNumber() { return aadhaarNumber; }
    public void setAadhaarNumber(String aadhaarNumber) { this.aadhaarNumber = aadhaarNumber; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
}
