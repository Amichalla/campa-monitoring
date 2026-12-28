package in.gov.campa.monitoring.service;

import in.gov.campa.monitoring.dto.OtpSentDto;
import in.gov.campa.monitoring.jpa.AppUser;

/**
 * One OTP, delivered to both the registered mobile number and email (BRD §4.6). The code is stored hashed, expires
 * after {@code app.monitoring.otp-ttl-minutes} and allows 5 attempts. Without an SMS/email gateway the code can be
 * echoed back to the client for UAT ({@code app.monitoring.otp-echo=true}); keep it false in production.
 */
public interface OtpService {

    OtpSentDto issue(String purpose, Long refId, AppUser user);

    void verify(String purpose, Long refId, AppUser user, String code);
}
