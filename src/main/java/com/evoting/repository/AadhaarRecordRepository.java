package com.evoting.repository;

import com.evoting.model.AadhaarRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AadhaarRecordRepository extends JpaRepository<AadhaarRecord, Long> {
    Optional<AadhaarRecord> findByAadhaarNumber(String aadhaarNumber);
    boolean existsByAadhaarNumber(String aadhaarNumber);
    List<AadhaarRecord> findAllByOrderByFullNameAsc();
}
