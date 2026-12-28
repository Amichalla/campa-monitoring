package in.gov.campa.monitoring.serviceImpl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.dto.OtpSentDto;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.OtpChallenge;
import in.gov.campa.monitoring.repository.OtpChallengeRepository;
import in.gov.campa.monitoring.service.OtpService;

/**
 * One OTP, delivered to both the registered mobile number and email (BRD §4.6). The code is stored hashed, expires
 * after {@code app.monitoring.otp-ttl-minutes} and allows 5 attempts. Without an SMS/email gateway the code can be
 * echoed back to the client for UAT ({@code app.monitoring.otp-echo=true}); keep it false in production.
 */
@Service
public class OtpServiceImpl implements OtpService {
    private static final Logger log = LoggerFactory.getLogger(OtpServiceImpl.class);
    public static final int MAX_ATTEMPTS = 5;

    private final OtpChallengeRepository otps;
    private final SecureRandom random = new SecureRandom();
    private final boolean echo;
    private final Duration ttl;

    public OtpServiceImpl(OtpChallengeRepository otps, @Value("${app.monitoring.otp-echo:true}") boolean echo,
            @Value("${app.monitoring.otp-ttl-minutes:10}") long ttlMinutes) {
        this.otps = otps;
        this.echo = echo;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    @Transactional
    @Override
    public OtpSentDto issue(String purpose, Long refId, AppUser user) {
        List<String> to = new ArrayList<>();
        if (user.getMobile() != null && !user.getMobile().isBlank()) to.add(mask(user.getMobile(), 2));
        if (user.getEmail() != null && !user.getEmail().isBlank()) to.add(maskEmail(user.getEmail()));
        if (to.isEmpty()) throw ApiException.badRequest("Register a mobile number or email in your profile to receive the OTP");

        otps.findFirstByPurposeAndRefIdAndUserIdAndConsumedFalseOrderByCreatedAtDesc(purpose, refId, user.getId())
                .ifPresent(old -> old.setConsumed(true));
        String code = String.format("%06d", random.nextInt(1_000_000));
        OtpChallenge c = new OtpChallenge();
        c.setPurpose(purpose);
        c.setRefId(refId);
        c.setUserId(user.getId());
        c.setCodeHash(hash(purpose, refId, user.getId(), code));
        c.setExpiresAt(Instant.now().plus(ttl));
        c.setSentTo(String.join(" & ", to));
        otps.save(c);
        log.info("OTP for {} #{} issued to {} ({})", purpose, refId, user.getUsername(), c.getSentTo());
        return new OtpSentDto(c.getSentTo(), ttl.toSeconds(), echo ? code : null);
    }

    @Transactional(noRollbackFor = ApiException.class)
    @Override
    public void verify(String purpose, Long refId, AppUser user, String code) {
        OtpChallenge c = otps.findFirstByPurposeAndRefIdAndUserIdAndConsumedFalseOrderByCreatedAtDesc(purpose, refId, user.getId())
                .orElseThrow(() -> ApiException.badRequest("Request an OTP first"));
        if (c.getExpiresAt().isBefore(Instant.now())) {
            c.setConsumed(true);
            throw ApiException.badRequest("OTP has expired - request a new one");
        }
        if (c.getAttempts() >= MAX_ATTEMPTS) {
            c.setConsumed(true);
            throw ApiException.badRequest("Too many attempts - request a new OTP");
        }
        c.setAttempts(c.getAttempts() + 1);
        if (!MessageDigest.isEqual(c.getCodeHash().getBytes(StandardCharsets.UTF_8),
                hash(purpose, refId, user.getId(), code == null ? "" : code.trim()).getBytes(StandardCharsets.UTF_8)))
            throw ApiException.badRequest("Incorrect OTP (" + (MAX_ATTEMPTS - c.getAttempts()) + " attempt(s) left)");
        c.setConsumed(true);
    }

    private static String hash(String purpose, Long refId, Long userId, String code) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256")
                    .digest((purpose + ':' + refId + ':' + userId + ':' + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String mask(String s, int keepEnd) {
        String t = s.trim();
        if (t.length() <= keepEnd) return t;
        return "*".repeat(t.length() - keepEnd) + t.substring(t.length() - keepEnd);
    }

    public static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return email;
        return email.charAt(0) + "*".repeat(Math.max(1, at - 2)) + email.charAt(at - 1) + email.substring(at);
    }
}
