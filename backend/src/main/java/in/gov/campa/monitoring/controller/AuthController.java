package in.gov.campa.monitoring.controller;

import org.springframework.http.ResponseEntity;
import in.gov.campa.monitoring.dto.ApiResponse;
import java.time.Instant;
import java.util.Locale;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.dto.UserDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.repository.UserRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.security.JwtService;
import in.gov.campa.monitoring.security.PariveshClient;

/** REST controller for Auth operations. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final PariveshClient parivesh;
    private final AppProperties props;
    private final CurrentUser current;
    /** Creates the Auth controller and initializes its dependencies. */

    public AuthController(UserRepository users, PasswordEncoder encoder, JwtService jwt, PariveshClient parivesh,
            AppProperties props, CurrentUser current) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.parivesh = parivesh;
        this.props = props;
        this.current = current;
    }

    /** Captcha is checked in the browser (login page); the API does not take one. */
    public record LoginRequest(@NotBlank String username, @NotBlank String password, String loginAs) {}

    public record LoginResponse(String token, UserDto user) {}

    /** TPM&E / local login (National, Facilitator, Team Lead, Ground Worker, Editorial ...). */
    @PostMapping("/login")
    @Transactional
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest req) {
        try {
            AppUser u = users.findByUsernameIgnoreCase(req.username().trim())
                    .filter(x -> x.getPasswordHash() != null && encoder.matches(req.password(), x.getPasswordHash()))
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid username or password"));
            CurrentUser.requireAccess(u);
            u.setLastLoginAt(Instant.now());
            return ApiResponse.ok(new LoginResponse(jwt.issue(u), UserDto.of(u)));
        } catch (Exception ex) {
            return ApiResponse.fail("AuthController.login", ex);
        }
    }

    /** PARIVESH single sign-on: validates against PARIVESH, then maps to a local account. */
    @PostMapping("/parivesh")
    @Transactional
    public ResponseEntity<ApiResponse<LoginResponse>> pariveshLogin(@Valid @RequestBody LoginRequest req) {
        try {
            // Accounts created inside the portal (e.g. a State/UT Authority added by National) sign in with their portal password.
            var local = users.findByUsernameIgnoreCase(req.username().trim())
                    .filter(x -> x.getSource() == AppUser.Source.LOCAL && x.getPasswordHash() != null
                            && encoder.matches(req.password(), x.getPasswordHash()));
            if (local.isPresent()) return login(req);
            var p = parivesh.login(req.username().trim(), req.password());
            Role known = knownRole(p.username(), req.username().trim(), p.roleName());
            AppUser u = users.findByUsernameIgnoreCase(p.username()).orElseGet(() -> {
                AppUser n = new AppUser();
                n.setUsername(p.username());
                n.setRole(fallbackRole(req.loginAs()));
                n.setSource(AppUser.Source.PARIVESH);
                return n;
            });
            if (u.getId() != null) CurrentUser.requireAccess(u);
            // Roles coming from configuration / PARIVESH win; otherwise keep what National assigned in User management.
            if (known != null && u.getSource() == AppUser.Source.PARIVESH) u.setRole(known);
            u.setFullName(p.fullName());
            if (p.email() != null) u.setEmail(p.email());
            if (p.mobile() != null) u.setMobile(p.mobile());
            if (p.designation() != null) u.setDesignation(p.designation());
            if (p.stateName() != null) u.setStateName(p.stateName());
            if (p.divisionName() != null) u.setDivisionName(p.divisionName());
            u.setLastLoginAt(Instant.now());
            u = users.save(u);
            return ApiResponse.ok(new LoginResponse(jwt.issue(u), UserDto.of(u)));
        } catch (Exception ex) {
            return ApiResponse.fail("AuthController.pariveshLogin", ex);
        }
    }

    /** Handles the me operation. */
    @GetMapping("/me")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<UserDto>> me() {
        try {
            return ApiResponse.ok(UserDto.of(current.get()));
        } catch (Exception ex) {
            return ApiResponse.fail("AuthController.me", ex);
        }
    }

    public record PasswordChange(@NotBlank String oldPassword, @NotBlank String newPassword) {}

    /** Handles the change password operation. */
    @PostMapping("/change-password")
    @Transactional
    public ResponseEntity<ApiResponse<Void>> changePassword(@Valid @RequestBody PasswordChange req) {
        try {
            AppUser u = current.get();
            if (u.getPasswordHash() == null || !encoder.matches(req.oldPassword(), u.getPasswordHash()))
                throw ApiException.badRequest("Current password is incorrect");
            if (req.newPassword().length() < 8) throw ApiException.badRequest("Password must be at least 8 characters");
            u.setPasswordHash(encoder.encode(req.newPassword()));
            users.save(u);
            return ApiResponse.ok(null);
        } catch (Exception ex) {
            return ApiResponse.fail("AuthController.changePassword", ex);
        }
    }

    /** Role decided by configuration or by the role PARIVESH reports; null when it cannot be determined. */
    private Role knownRole(String pariveshUsername, String typedUsername, String roleName) {
        var cfg = props.parivesh();
        if (listed(cfg.nationalUsers(), pariveshUsername, typedUsername)) return Role.NATIONAL_ADMIN;
        if (listed(cfg.stateUsers(), pariveshUsername, typedUsername)) return Role.STATE_REVIEWER;
        String r = roleName == null ? "" : roleName.toLowerCase(Locale.ROOT);
        if (r.contains("dfo") || r.contains("division")) return Role.DFO;
        if (r.contains("state") || r.contains("nodal") || r.contains("pccf")) return Role.STATE_REVIEWER;
        return null;
    }

    /**
     * Role for a new PARIVESH account whose role is unknown: the "Login As" choice, limited to State / DFO
     * (National is never self-assigned - it must be configured or granted by National in User management).
     */
    private Role fallbackRole(String loginAs) {
        if ("STATE".equalsIgnoreCase(loginAs)) return Role.STATE_REVIEWER;
        if ("DFO".equalsIgnoreCase(loginAs)) return Role.DFO;
        try {
            return Role.valueOf(props.parivesh().defaultRole());
        } catch (Exception e) {
            return Role.DFO;
        }
    }

    /** Provides the listed helper used by this controller. */
    private static boolean listed(String csv, String... names) {
        if (csv == null || csv.isBlank()) return false;
        for (String entry : csv.split(","))
            for (String n : names)
                if (n != null && entry.trim().equalsIgnoreCase(n.trim())) return true;
        return false;
    }
}
