package com.evoting.controller;

import com.evoting.model.Voter;
import com.evoting.repository.VoterRepository;
import com.evoting.service.AadhaarService;
import com.evoting.service.MailService;
import com.evoting.service.OtpService;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Forgot password module: the voter enters the Aadhaar number, receives an OTP on the registered e-mail
 * and uses it to set a new password. The pages answer the same way whether or not an account exists, so
 * they cannot be used to find out who is registered.
 */
@Controller
@RequestMapping("/voter")
public class PasswordResetController {

    private static final String RESET_AADHAAR = "passwordResetAadhaar";

    private final VoterRepository voterRepository;
    private final OtpService otpService;
    private final MailService mailService;
    private final PasswordEncoder passwordEncoder;

    public PasswordResetController(VoterRepository voterRepository, OtpService otpService,
                                   MailService mailService, PasswordEncoder passwordEncoder) {
        this.voterRepository = voterRepository;
        this.otpService = otpService;
        this.mailService = mailService;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping("/forgot-password")
    public String forgotForm() {
        return "voter/forgot-password";
    }

    @PostMapping("/forgot-password")
    public String requestOtp(@RequestParam String aadhaar, HttpSession session, RedirectAttributes flash) {
        String number = AadhaarService.normalizeNumber(aadhaar);
        if (!number.matches("\\d{12}")) {
            flash.addFlashAttribute("error", "Aadhaar number must be 12 digits.");
            return "redirect:/voter/forgot-password";
        }
        session.setAttribute(RESET_AADHAAR, number);
        // Sent in the background: the response time must not reveal whether the account exists
        voterRepository.findByNationalId(number)
                .ifPresent(v -> otpService.send(v, OtpService.Purpose.PASSWORD_RESET, false));
        flash.addFlashAttribute("success",
                "If this Aadhaar number is registered, an OTP has been sent to its registered email.");
        return "redirect:/voter/reset-password";
    }

    @GetMapping("/reset-password")
    public String resetForm(HttpSession session, Model model) {
        if (session.getAttribute(RESET_AADHAAR) == null) return "redirect:/voter/forgot-password";
        model.addAttribute("validMinutes", otpService.getValidMinutes());
        model.addAttribute("smtpEnabled", mailService.isSmtpEnabled());
        return "voter/reset-password";
    }

    @PostMapping("/reset-password")
    public String reset(@RequestParam String otp, @RequestParam String password,
                        @RequestParam String confirmPassword, HttpSession session, RedirectAttributes flash) {
        String number = (String) session.getAttribute(RESET_AADHAAR);
        if (number == null) return "redirect:/voter/forgot-password";

        // Checked before the OTP, so that a typing mistake here does not use up the code
        String error = null;
        if (password.length() < 6 || password.length() > 72) error = "Password must be 6 to 72 characters long.";
        else if (!password.equals(confirmPassword)) error = "Passwords do not match.";

        Voter voter = null;
        if (error == null) {
            voter = voterRepository.findByNationalId(number).orElse(null);
            if (voter == null
                    || otpService.verify(voter, OtpService.Purpose.PASSWORD_RESET, otp) != OtpService.VerifyResult.OK) {
                error = "Invalid or expired OTP. Check the code, or request a new one.";
            }
        }
        if (error != null) {
            flash.addFlashAttribute("error", error);
            return "redirect:/voter/reset-password";
        }

        voter.setPasswordHash(passwordEncoder.encode(password));
        voterRepository.save(voter);
        session.removeAttribute(RESET_AADHAAR);
        mailService.sendLater(voter.getEmail(), "SecureVote: your password was changed",
                "Dear " + voter.getFullName() + ",\n\nThe password of your SecureVote account was just changed.\n"
                        + "If you did not do this, contact the election authority immediately.\n\nSecureVote");
        return "redirect:/voter/login?reset";
    }
}
