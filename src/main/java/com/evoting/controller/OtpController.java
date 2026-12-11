package com.evoting.controller;

import com.evoting.model.Voter;
import com.evoting.repository.VoterRepository;
import com.evoting.service.MailService;
import com.evoting.service.OtpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;

/**
 * Second login step: after the Aadhaar number and password are accepted the voter only holds ROLE_PRE_OTP.
 * Entering the code e-mailed to the registered address upgrades the session to ROLE_VOTER.
 */
@Controller
@RequestMapping("/voter/otp")
public class OtpController {

    private final VoterRepository voterRepository;
    private final OtpService otpService;
    private final MailService mailService;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public OtpController(VoterRepository voterRepository, OtpService otpService, MailService mailService) {
        this.voterRepository = voterRepository;
        this.otpService = otpService;
        this.mailService = mailService;
    }

    @GetMapping
    public String form(Principal principal, Model model) {
        model.addAttribute("maskedEmail", currentVoter(principal).getMaskedEmail());
        model.addAttribute("validMinutes", otpService.getValidMinutes());
        model.addAttribute("smtpEnabled", mailService.isSmtpEnabled());
        return "voter/otp";
    }

    @PostMapping
    public String verify(@RequestParam String otp, Principal principal, HttpServletRequest request,
                         HttpServletResponse response, RedirectAttributes flash) {
        Voter voter = currentVoter(principal);
        OtpService.VerifyResult result = otpService.verify(voter, OtpService.Purpose.LOGIN, otp);
        if (result != OtpService.VerifyResult.OK) {
            flash.addFlashAttribute("error", switch (result) {
                case WRONG -> "Incorrect OTP. Please check the code and try again.";
                case TOO_MANY_ATTEMPTS -> "Too many incorrect attempts. Request a new OTP.";
                default -> "This OTP has expired. Request a new one.";
            });
            return "redirect:/voter/otp";
        }

        request.changeSessionId();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        var authorities = AuthorityUtils.createAuthorityList("ROLE_VOTER");
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new User(voter.getEmail(), "", authorities), null, authorities));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        return "redirect:/voter/dashboard";
    }

    @PostMapping("/resend")
    public String resend(Principal principal, RedirectAttributes flash) {
        OtpService.SendResult result = otpService.send(currentVoter(principal), OtpService.Purpose.LOGIN, true);
        flash.addFlashAttribute(result == OtpService.SendResult.SENT ? "success" : "error", switch (result) {
            case SENT -> "A new OTP has been sent to your registered email.";
            case TOO_SOON -> "An OTP was sent a moment ago. Please wait a minute before requesting another.";
            case LIMIT_REACHED -> "Too many OTP requests. Please try again after 15 minutes.";
            case MAIL_FAILED -> "The OTP email could not be sent. Please try again or contact the election authority.";
        });
        return "redirect:/voter/otp";
    }

    private Voter currentVoter(Principal principal) {
        return voterRepository.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
