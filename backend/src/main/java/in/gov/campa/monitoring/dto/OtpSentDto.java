package in.gov.campa.monitoring.dto;

/** {@code devCode} is only populated when app.monitoring.otp-echo=true (no SMS/email gateway configured). */
public record OtpSentDto(String sentTo, long expiresInSeconds, String devCode) {
}
