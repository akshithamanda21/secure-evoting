package com.evoting.controller;

import com.evoting.model.AadhaarRecord;
import com.evoting.repository.AadhaarRecordRepository;
import com.evoting.repository.VoterRepository;
import com.evoting.service.AadhaarService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/** Admin management of the simulated Aadhaar registry that voter details are verified against. */
@Controller
@RequestMapping("/admin/aadhaar")
public class AadhaarAdminController {

    /** A registry record and whether a voter has registered with it. */
    public record RegistryRow(AadhaarRecord record, boolean registered) { }

    private final AadhaarRecordRepository registry;
    private final VoterRepository voterRepository;

    public AadhaarAdminController(AadhaarRecordRepository registry, VoterRepository voterRepository) {
        this.registry = registry;
        this.voterRepository = voterRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<RegistryRow> rows = registry.findAllByOrderByFullNameAsc().stream()
                .map(r -> new RegistryRow(r, voterRepository.existsByNationalId(r.getAadhaarNumber()))).toList();
        model.addAttribute("rows", rows);
        return "admin/aadhaar";
    }

    @PostMapping
    public String add(@RequestParam String aadhaarNumber, @RequestParam String fullName,
                      @RequestParam String dateOfBirth, @RequestParam String phone,
                      @RequestParam(required = false) String address, RedirectAttributes flash) {
        aadhaarNumber = AadhaarService.normalizeNumber(aadhaarNumber);
        phone = phone.trim();
        LocalDate dob = null;
        try {
            dob = LocalDate.parse(dateOfBirth);
        } catch (DateTimeParseException ignored) {
            // reported below
        }
        String error = null;
        if (!AadhaarService.isWellFormed(aadhaarNumber)) error = "Aadhaar number must be 12 digits.";
        else if (fullName.isBlank() || fullName.length() > 100) error = "Full name is required (max 100 characters).";
        else if (dob == null || dob.isAfter(LocalDate.now())) error = "Enter a valid date of birth.";
        else if (!phone.matches("\\d{10}")) error = "Mobile number must be 10 digits.";
        else if (registry.existsByAadhaarNumber(aadhaarNumber)) error = "This Aadhaar number is already in the registry.";

        if (error != null) {
            flash.addFlashAttribute("error", error);
        } else {
            String cleanAddress = address == null || address.isBlank() ? null
                    : address.trim().substring(0, Math.min(255, address.trim().length()));
            registry.save(new AadhaarRecord(aadhaarNumber, fullName.trim().replaceAll("\\s+", " "), dob, phone, cleanAddress));
            flash.addFlashAttribute("success", "Aadhaar record added. This person can now register as a voter.");
        }
        return "redirect:/admin/aadhaar";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id, RedirectAttributes flash) {
        AadhaarRecord record = registry.findById(id).orElse(null);
        if (record == null) {
            flash.addFlashAttribute("error", "Aadhaar record not found.");
        } else if (voterRepository.existsByNationalId(record.getAadhaarNumber())) {
            flash.addFlashAttribute("error", "A voter is registered with this Aadhaar number, so the record cannot be removed.");
        } else {
            registry.delete(record);
            flash.addFlashAttribute("success", "Aadhaar record removed.");
        }
        return "redirect:/admin/aadhaar";
    }
}
