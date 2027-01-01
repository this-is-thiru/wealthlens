package com.thiru.wealthlens.identity.auth.service;

import com.thiru.wealthlens.identity.auth.config.RegistrationAccess;
import com.thiru.wealthlens.identity.auth.dto.AuthHelper;
import com.thiru.wealthlens.identity.auth.dto.LoginResponse;
import com.thiru.wealthlens.identity.auth.dto.PasswordChangeRequest;
import com.thiru.wealthlens.identity.auth.dto.PasswordRefusal;
import com.thiru.wealthlens.identity.auth.dto.RefreshResponse;
import com.thiru.wealthlens.identity.auth.dto.RegistrationRequest;
import com.thiru.wealthlens.identity.auth.entity.RefreshToken;
import com.thiru.wealthlens.identity.auth.entity.UserDetail;
import com.thiru.wealthlens.identity.auth.repository.UserDetailsRepository;
import com.thiru.wealthlens.identity.privacy.HeldAccounts;
import com.thiru.wealthlens.identity.privacy.PrivacyConsents;
import com.thiru.wealthlens.identity.privacy.PrivacyNotice;
import com.thiru.wealthlens.identity.privacy.RegistrationRefusal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Log4j2
@Service
@RequiredArgsConstructor
public class AuthService {

    private final RegistrationAccess registrationAccess;
    private final UserDetailsRepository userDetailsRepo;
    private final PasswordEncoder passwordEncoder;
    private final HeldAccounts heldAccounts;
    private final RegisteredUserDirectory signIns;
    private final PrivacyConsents privacyConsents;
    private final Clock clock;
    private final AccessTokens accessTokens;
    private final RefreshTokens refreshTokens;

    public void addUser(RegistrationRequest request) {
        if (!registrationAccess.open()) {
            throw RegistrationRefusal.of(RegistrationRefusal.Reason.REGISTRATION_CLOSED, "Registration is closed");
        }

        // The notice first, and one answer for a taken and a held address naming neither (W-358d2, D-884 C2a): registration should not
        // tell a stranger whether an address has an account. Without mail to confirm an address (W-363) a free one still succeeds.
        privacyConsents.requireCurrent(request.getPrivacyNoticeVersion());
        // The login is erased last; until the erasure is recorded done, the email is not free (W-237d).
        if (userDetailsRepo.findByEmail(request.getEmail()).isPresent() || heldAccounts.contains(request.getEmail())) {
            throw RegistrationRefusal.of(RegistrationRefusal.Reason.EMAIL_NOT_ACCEPTED, "This email cannot be registered");
        }

        UserDetail userEntity = new UserDetail();
        userEntity.setEmail(request.getEmail());
        userEntity.setPassword(passwordEncoder.encode(request.getPassword()));
        // A role above USER is granted by the owner, never chosen at registration (W-255; runbook §0.1).
        userEntity.setRoles(AuthHelper.Role.USER.name());
        LocalDateTime registeredAt = nowUtc();
        userEntity.setLastSignedInAt(registeredAt);
        userDetailsRepo.save(userEntity);
        privacyConsents.recordConsent(request.getEmail(), request.getPrivacyNoticeVersion(), registeredAt);
    }


    public void changePassword(String email, PasswordChangeRequest request) {

        if (Objects.equals(request.password(), request.newPassword())) {
            throw PasswordRefusal.of(PasswordRefusal.Reason.SAME_PASSWORD, "Old password cannot be same as new password");
        }

        Optional<UserDetail> optionalUserDetails = userDetailsRepo.findByEmail(email);
        if (optionalUserDetails.isEmpty()) {
            throw new UsernameNotFoundException("User with email " + email + " not found");
        }

        UserDetail userEntity = optionalUserDetails.get();
        if (!passwordEncoder.matches(request.password(), userEntity.getPassword())) {
            throw PasswordRefusal.of(PasswordRefusal.Reason.CURRENT_PASSWORD_WRONG, "Invalid old password");
        }
        signIns.storePassword(email, passwordEncoder.encode(request.newPassword()));
        // Whoever held a refresh token signs in again with the new password (W-358b).
        refreshTokens.endAll(email);
    }

    /**
     * Called only after a successful sign-in, which is what keeps the account's purpose served (W-249), and which gives an
     * account registered before W-250 the notice it was never shown (Act s.5(2)(a)).
     */
    public LoginResponse generateToken(String username, Authentication authentication) {
        LocalDateTime signedInAt = nowUtc();
        signIns.recordSignIn(username, signedInAt);
        String noticeVersion = privacyConsents.recordNotice(username, signedInAt);
        return createToken(username, authentication, noticeVersion);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MILLIS);
    }

    private LoginResponse createToken(String username, Authentication authentication, String noticeVersion) {
        List<String> authorities = authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        List<String> factors = authentication.getAuthorities().stream().filter(FactorGrantedAuthority.class::isInstance)
                .map(GrantedAuthority::getAuthority).toList();
        String accessToken = accessTokens.issue(username, authorities);
        String refreshToken = refreshTokens.start(username, factors);
        return LoginResponse.from(accessToken, (int) AccessTokens.LIFETIME.toSeconds(), refreshToken, PrivacyNotice.PAGE, noticeVersion);
    }

    /**
     * Rotates a refresh token (W-358b). The roles are read again, so a role granted or withdrawn holds from the next refresh; an
     * account held or erased since the sign-in is refused, and its family ended.
     */
    public RefreshResponse refresh(String presented) {
        RefreshToken spent = refreshTokens.spend(presented);
        UserDetailsImpl user = userDetailsRepo.findByEmail(spent.getEmail()).filter(login -> !heldAccounts.contains(login.getEmail()))
                .map(UserDetailsImpl::new).orElseThrow(() -> {
                    refreshTokens.endFamily(spent.getFamilyId());
                    return RefreshTokens.refused();
                });
        List<String> authorities = Stream.concat(user.getAuthorities().stream().map(GrantedAuthority::getAuthority), spent.getFactors().stream())
                .toList();
        String accessToken = accessTokens.issue(user.getUsername(), authorities);
        return new RefreshResponse(accessToken, AccessTokens.LIFETIME.toSeconds(), refreshTokens.succeed(spent));
    }

    public void logout(String presented) {
        refreshTokens.end(presented);
    }
}
