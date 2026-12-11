package com.evoting.config;

import com.evoting.repository.AdminRepository;
import com.evoting.repository.VoterRepository;
import com.evoting.service.AadhaarService;
import com.evoting.service.OtpService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/**
 * Two separate login areas: /admin/** for the election authority and everything else for voters.
 */
@Configuration
public class SecurityConfig {

    private final AdminRepository adminRepository;
    private final VoterRepository voterRepository;
    private final AadhaarService aadhaarService;
    private final OtpService otpService;

    public SecurityConfig(AdminRepository adminRepository, VoterRepository voterRepository,
                          AadhaarService aadhaarService, OtpService otpService) {
        this.adminRepository = adminRepository;
        this.voterRepository = voterRepository;
        this.aadhaarService = aadhaarService;
        this.otpService = otpService;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @Order(1)
    public SecurityFilterChain adminSecurity(HttpSecurity http, PasswordEncoder encoder) throws Exception {
        UserDetailsService admins = username -> adminRepository.findByUsername(username)
                .map(a -> User.withUsername(a.getUsername()).password(a.getPasswordHash()).roles("ADMIN").build())
                .orElseThrow(() -> new UsernameNotFoundException("Admin not found"));

        http.securityMatcher("/admin/**")
                .authenticationProvider(provider(admins, encoder))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin/login").permitAll()
                        .anyRequest().hasRole("ADMIN"))
                .formLogin(form -> form
                        .loginPage("/admin/login")
                        .loginProcessingUrl("/admin/login")
                        .defaultSuccessUrl("/admin/dashboard", true)
                        .failureUrl("/admin/login?error"))
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/?logout"));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain voterSecurity(HttpSecurity http, PasswordEncoder encoder) throws Exception {
        // Voters log in with their Aadhaar number. It is verified against the Aadhaar registry on every
        // login; the session is still identified by the voter's email, as before. The password only gives
        // ROLE_PRE_OTP: OtpController grants ROLE_VOTER after the e-mailed OTP has been entered.
        UserDetailsService voters = aadhaar -> voterRepository.findByNationalId(AadhaarService.normalizeNumber(aadhaar))
                .filter(aadhaarService::isVerifiedForLogin)
                .map(v -> User.withUsername(v.getEmail()).password(v.getPasswordHash()).roles("PRE_OTP").build())
                .orElseThrow(() -> new UsernameNotFoundException("Voter not found"));

        http.authenticationProvider(provider(voters, encoder))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/voter/login", "/voter/register", "/voter/aadhaar/verify",
                                "/voter/forgot-password", "/voter/reset-password").permitAll()
                        .requestMatchers("/voter/otp", "/voter/otp/resend").hasRole("PRE_OTP")
                        .requestMatchers("/voter/**").hasRole("VOTER")
                        .anyRequest().permitAll())
                .formLogin(form -> form
                        .loginPage("/voter/login")
                        .loginProcessingUrl("/voter/login")
                        .usernameParameter("aadhaar")
                        .successHandler(sendLoginOtp())
                        .failureUrl("/voter/login?error"))
                .exceptionHandling(errors -> errors.accessDeniedHandler((request, response, denied) -> {
                    // A voter who has not entered the OTP yet is sent to the OTP page
                    if (hasRole(SecurityContextHolder.getContext().getAuthentication(), "ROLE_PRE_OTP")) {
                        response.sendRedirect(request.getContextPath() + "/voter/otp");
                    } else {
                        new AccessDeniedHandlerImpl().handle(request, response, denied);
                    }
                }))
                .logout(logout -> logout
                        .logoutUrl("/voter/logout")
                        .logoutSuccessUrl("/?logout"));
        return http.build();
    }

    /** After a correct password: e-mails the login OTP and opens the OTP page. */
    private AuthenticationSuccessHandler sendLoginOtp() {
        return (request, response, authentication) -> {
            OtpService.SendResult result = voterRepository.findByEmail(authentication.getName())
                    .map(v -> otpService.send(v, OtpService.Purpose.LOGIN, true))
                    .orElseThrow();
            String query = switch (result) {
                case SENT, TOO_SOON -> "";
                case LIMIT_REACHED -> "?limit";
                case MAIL_FAILED -> "?mailError";
            };
            response.sendRedirect(request.getContextPath() + "/voter/otp" + query);
        };
    }

    private static boolean hasRole(Authentication authentication, String role) {
        return authentication != null
                && authentication.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(role));
    }

    private static DaoAuthenticationProvider provider(UserDetailsService users, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
        provider.setPasswordEncoder(encoder);
        return provider;
    }
}
