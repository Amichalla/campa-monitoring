package in.gov.campa.monitoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SubmitRequest(@NotBlank @Pattern(regexp = "\\d{6}", message = "Enter the 6 digit OTP") String otp) {
}
