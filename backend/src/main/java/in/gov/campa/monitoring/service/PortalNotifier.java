package in.gov.campa.monitoring.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import in.gov.campa.monitoring.constant.Role;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.EntityAssignment;
import in.gov.campa.monitoring.repository.UserRepository;

/**
 * Portal, email and WhatsApp notifications for the triggers of the M&E process flow
 * ("Notification Triggering Conditions", "Recommended Email Templates" and "Recommended WhatsApp Templates").
 * WhatsApp texts never carry passwords, Aadhaar details or monitoring data.
 */
@Service
public class PortalNotifier {
    public static final String PORTAL = "CAMPA M&E Portal";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private static final String FOOTER = "\n\nRegards,\n" + PORTAL + "\n\nThis is a system-generated message. Please do not reply.";

    /** Trigger codes stored with each portal notification. */
    public enum Event {
        ENTITY_ACTIVATED, ENTITY_DISABLED, ENTITY_RESTORED, FACILITATOR_CHANGED, PACKAGE_ALLOCATED, WORK_ASSIGNED,
        LOCATION_RELEASED, FORM_SUBMITTED, FORM_RETURNED, FORM_APPROVED, REPORT_SUBMITTED, REPORT_RETURNED,
        REPORT_ACCEPTED, CONTRACT_EXPIRING, CONTRACT_EXPIRED, ACCOUNT_CREATED, ASSIGNMENT_CLOSED
    }

    private final NotificationService portal;
    private final MessagingService messages;
    private final UserRepository users;
    private final String baseUrl;

    public PortalNotifier(NotificationService portal, MessagingService messages, UserRepository users,
            @Value("${app.public-base-url:http://localhost:4200}") String baseUrl) {
        this.portal = portal;
        this.messages = messages;
        this.users = users;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public List<AppUser> stateAuthorities(String stateName) {
        return stateName == null ? List.of() : users.findByRoleAndStateNameIgnoreCaseAndActiveTrue(Role.STATE_REVIEWER, stateName);
    }

    // ------------------------------------------------------------------ Monitoring Entity / assignment

    /** Email template 1 + WhatsApp template 1. {@code tempPassword} is emailed only, never stored in the log. */
    public void entityActivated(EntityAssignment a, AppUser facilitator, String tempPassword) {
        String url = "/assignments/" + a.getId();
        List<AppUser> to = with(stateAuthorities(a.getStateName()), facilitator);
        portal.notifyEvent(to, Event.ENTITY_ACTIVATED.name(), "Monitoring Entity activated",
                a.getEntityName() + " has been activated for " + a.getStateName() + " (" + packages(a) + ").", url,
                a.getStateName(), a.getEntityName());
        if (facilitator == null) return;
        String subject = "Monitoring Entity Account Activated | " + PORTAL;
        String body = "Dear " + facilitator.getFullName() + ",\n\n"
                + "Your Monitoring Entity, " + a.getEntityName() + ", has been activated on the " + PORTAL + " for "
                + a.getStateName() + ".\n\n"
                + "Assignment Details:\n"
                + "Package: " + packages(a) + "\n"
                + "Activation Date: " + date(LocalDate.now()) + "\n"
                + "Contract Expiry Date: " + date(a.getEndDate()) + "\n"
                + "Login ID: " + facilitator.getUsername() + "\n"
                + "Password: {{PASSWORD}}\n\n"
                + "Please access the portal using the secure link below and change your password after the first login:\n"
                + link("/login") + FOOTER;
        messages.email(facilitator.getId(), facilitator.getEmail(), "ENTITY_ACTIVATION", subject,
                pw(body, tempPassword == null ? "(unchanged)" : tempPassword), pw(body, "********"));
        messages.whatsapp(facilitator.getId(), facilitator.getMobile(), "ACCOUNT_ACTIVATION",
                PORTAL + ": Your account for " + a.getEntityName()
                        + " has been activated. Complete setup using the secure instructions sent to your registered email.");
    }

    /** Email template 2 + WhatsApp template 7. */
    public void entityDisabled(EntityAssignment a, AppUser facilitator, String reason, boolean suspended) {
        String word = suspended ? "suspended" : "disabled";
        String url = "/assignments/" + a.getId();
        List<AppUser> stateUsers = stateAuthorities(a.getStateName());
        portal.notifyEvent(with(stateUsers, facilitator), Event.ENTITY_DISABLED.name(), "Monitoring Entity " + word,
                "Access for " + a.getEntityName() + " has been " + word + " with effect from " + date(a.getEffectiveDate())
                        + ". Reason: " + reason, url, a.getStateName(), a.getEntityName());
        String subject = "Monitoring Entity Access " + capital(word) + " | " + PORTAL;
        for (AppUser u : with(stateUsers, facilitator)) {
            String body = "Dear " + u.getFullName() + ",\n\n"
                    + "Access for Monitoring Entity " + a.getEntityName() + " has been " + word + " for the following assignment:\n\n"
                    + "State/UT: " + a.getStateName() + "\n"
                    + "Assignment: " + assignmentRef(a) + "\n"
                    + "Effective Date: " + date(a.getEffectiveDate()) + "\n"
                    + "Reason: " + reason + "\n\n"
                    + "Please contact the concerned State/UT Authority for clarification." + FOOTER;
            messages.email(u.getId(), u.getEmail(), "ENTITY_ACCESS_DISABLED", subject, body, null);
        }
        if (facilitator != null)
            messages.whatsapp(facilitator.getId(), facilitator.getMobile(), "ACCESS_DISABLED",
                    PORTAL + ": Access for " + a.getEntityName()
                            + " has been " + word + " for the affected assignment. Contact your State/UT Authority.");
    }

    public void entityRestored(EntityAssignment a, AppUser facilitator) {
        String url = "/assignments/" + a.getId();
        List<AppUser> to = with(stateAuthorities(a.getStateName()), facilitator);
        portal.notifyEvent(to, Event.ENTITY_RESTORED.name(), "Monitoring Entity access restored",
                "Access for " + a.getEntityName() + " has been restored for " + a.getStateName() + ".", url, a.getStateName(),
                a.getEntityName());
        if (facilitator != null) {
            messages.email(facilitator.getId(), facilitator.getEmail(), "ENTITY_ACCESS_RESTORED",
                    "Monitoring Entity Access Restored | " + PORTAL,
                    "Dear " + facilitator.getFullName() + ",\n\nAccess for Monitoring Entity " + a.getEntityName()
                            + " has been restored for assignment " + assignmentRef(a) + " (" + a.getStateName() + ").\n\n"
                            + link("/login") + FOOTER, null);
            messages.whatsapp(facilitator.getId(), facilitator.getMobile(), "ACCESS_RESTORED",
                    PORTAL + ": Access for " + a.getEntityName() + " has been restored. Please log in to continue.");
        }
    }

    /** Email template 4 + WhatsApp template 8, plus a deactivation notice for the previous facilitator. */
    public void facilitatorReplaced(EntityAssignment a, AppUser newFacilitator, AppUser previous, String tempPassword) {
        String url = "/assignments/" + a.getId();
        List<AppUser> stateUsers = stateAuthorities(a.getStateName());
        portal.notifyEvent(with(stateUsers, newFacilitator), Event.FACILITATOR_CHANGED.name(), "Portal Facilitator changed",
                "Account replacement completed for " + a.getEntityName() + ": " + newFacilitator.getFullName()
                        + " is now the Portal Facilitator" + (previous == null ? "" : " (replacing " + previous.getFullName() + ")")
                        + ".", url, a.getStateName(), a.getEntityName());
        String subject = "Portal Facilitator Account Activated | " + PORTAL;
        String body = "Dear " + newFacilitator.getFullName() + ",\n\n"
                + "You have been authorised as the Portal Facilitator for " + a.getEntityName() + ".\n"
                + "Your account is now available for activation.\n\n"
                + "Login ID: " + newFacilitator.getUsername() + "\n"
                + "Password: {{PASSWORD}}\n\n"
                + "Please use the secure link below to complete your login setup:\n" + link("/login") + FOOTER;
        messages.email(newFacilitator.getId(), newFacilitator.getEmail(), "FACILITATOR_REPLACEMENT", subject,
                pw(body, tempPassword == null ? "(sent separately)" : tempPassword), pw(body, "********"));
        for (AppUser s : stateUsers)
            messages.email(s.getId(), s.getEmail(), "FACILITATOR_REPLACEMENT", subject,
                    "Dear " + s.getFullName() + ",\n\n" + newFacilitator.getFullName() + " has been authorised as the Portal Facilitator for "
                            + a.getEntityName() + " (" + assignmentRef(a) + ")." + FOOTER, null);
        messages.whatsapp(newFacilitator.getId(), newFacilitator.getMobile(), "FACILITATOR_REPLACEMENT",
                PORTAL + ": You have been assigned as Portal Facilitator for " + a.getEntityName()
                        + ". Please check your registered email for activation instructions.");
        if (previous != null)
            messages.email(previous.getId(), previous.getEmail(), "FACILITATOR_DEACTIVATION",
                    "Portal Facilitator Account Deactivated | " + PORTAL,
                    "Dear " + previous.getFullName() + ",\n\nYour Portal Facilitator account for " + a.getEntityName()
                            + " has been deactivated because a new Portal Facilitator has been authorised by the State/UT Authority."
                            + FOOTER, null);
    }

    /** WhatsApp template 2. */
    public void packageAllocated(EntityAssignment a, AppUser facilitator, String packageLabel, String url) {
        portal.notifyEvent(with(List.of(), facilitator), Event.PACKAGE_ALLOCATED.name(), packageLabel + " allocated",
                packageLabel + " has been allocated to " + a.getEntityName() + " for " + a.getStateName() + ".", url,
                a.getStateName(), a.getEntityName());
        if (facilitator != null)
            messages.whatsapp(facilitator.getId(), facilitator.getMobile(), "PACKAGE_ALLOCATION",
                    PORTAL + ": " + packageLabel + " has been allocated to " + a.getEntityName() + " for " + a.getStateName()
                            + ". Please log in to view details.");
    }

    public void assignmentClosed(EntityAssignment a, AppUser facilitator) {
        portal.notifyEvent(with(stateAuthorities(a.getStateName()), facilitator), Event.ASSIGNMENT_CLOSED.name(), "Assignment closed",
                "Assignment " + assignmentRef(a) + " of " + a.getEntityName() + " has been closed.", "/assignments/" + a.getId(),
                a.getStateName(), a.getEntityName());
    }

    /** Email template 3 + WhatsApp template 6. */
    public void contractExpiring(EntityAssignment a, AppUser facilitator, long days) {
        String url = "/assignments/" + a.getId();
        List<AppUser> to = with(stateAuthorities(a.getStateName()), facilitator);
        portal.notifyEvent(to, Event.CONTRACT_EXPIRING.name(), "Contract expiry reminder",
                "The contract of " + a.getEntityName() + " will expire in " + days + " day(s) on " + date(a.getEndDate()) + ".",
                url, a.getStateName(), a.getEntityName());
        for (AppUser u : to) {
            messages.email(u.getId(), u.getEmail(), "CONTRACT_EXPIRY_REMINDER", "Contract Expiry Reminder | " + a.getEntityName(),
                    "Dear " + u.getFullName() + ",\n\n"
                            + "The contract of " + a.getEntityName() + " will expire in " + days + " days.\n\n"
                            + "State/UT: " + a.getStateName() + "\n"
                            + "Contract Number: " + nz(a.getContractNo()) + "\n"
                            + "Expiry Date: " + date(a.getEndDate()) + "\n\n"
                            + "Please review the contract and take the necessary action before expiry.\n\n"
                            + "View Contract: " + link(url) + FOOTER, null);
            messages.whatsapp(u.getId(), u.getMobile(), "CONTRACT_EXPIRY",
                    PORTAL + ": The contract of " + a.getEntityName() + " will expire in " + days + " days on "
                            + date(a.getEndDate()) + ". Please take necessary action.");
        }
    }

    public void contractExpired(EntityAssignment a) {
        String url = "/assignments/" + a.getId();
        List<AppUser> stateUsers = stateAuthorities(a.getStateName());
        portal.notifyEvent(stateUsers, Event.CONTRACT_EXPIRED.name(), "Contract expired",
                "The contract of " + a.getEntityName() + " (" + nz(a.getContractNo()) + ") expired on " + date(a.getEndDate())
                        + ". Take action under the approved rule.", url, a.getStateName(), a.getEntityName());
        for (AppUser u : stateUsers)
            messages.email(u.getId(), u.getEmail(), "CONTRACT_EXPIRED", "Contract Expired | " + a.getEntityName(),
                    "Dear " + u.getFullName() + ",\n\nThe contract of " + a.getEntityName() + " expired on " + date(a.getEndDate())
                            + ".\n\nState/UT: " + a.getStateName() + "\nContract Number: " + nz(a.getContractNo())
                            + "\n\nPlease take action under the approved rule.\n\nView Contract: " + link(url) + FOOTER, null);
    }

    // ------------------------------------------------------------------ team accounts

    /** Login details for a Team Lead / Field Enumerator created by the Portal Facilitator. */
    public void accountCreated(AppUser u, AppUser createdBy, String password) {
        portal.notifyEvent(List.of(u), Event.ACCOUNT_CREATED.name(), "Welcome to the " + PORTAL,
                "Your " + u.getRole().getLabel() + " account was created by " + createdBy.getFullName() + ".", "/dashboard",
                u.getStateName(), u.getOrganisation());
        String body = "Dear " + u.getFullName() + ",\n\n"
                + "Your " + u.getRole().getLabel() + " account has been created on the " + PORTAL
                + (u.getOrganisation() == null ? "" : " for " + u.getOrganisation()) + ".\n\n"
                + "Login ID: " + u.getUsername() + "\n"
                + "Password: {{PASSWORD}}\n\n"
                + "Please log in using the secure link below and change your password after the first login:\n" + link("/login") + FOOTER;
        messages.email(u.getId(), u.getEmail(), "ACCOUNT_CREATED", "Your Account Details | " + PORTAL,
                pw(body, password == null ? "(set by your Portal Facilitator)" : password), pw(body, "********"));
        messages.whatsapp(u.getId(), u.getMobile(), "ACCOUNT_CREATED",
                PORTAL + ": Your " + u.getRole().getLabel() + " account has been created. Please check your registered email for login instructions.");
    }

    // ------------------------------------------------------------------ field work and review

    /** WhatsApp template 3. */
    public void workAssigned(AppUser enumerator, String detail, String url) {
        portal.notifyEvent(List.of(enumerator), Event.WORK_ASSIGNED.name(), "New monitoring work assigned", detail, url,
                enumerator.getStateName(), enumerator.getOrganisation());
        messages.whatsapp(enumerator.getId(), enumerator.getMobile(), "WORK_ASSIGNMENT",
                PORTAL + ": New monitoring work has been assigned to you. Please log in to view your work list.");
    }

    public void locationReleased(Collection<AppUser> to, String stateName, String entityName, String detail, String url) {
        portal.notifyEvent(to, Event.LOCATION_RELEASED.name(), "Monitoring location released", detail, url, stateName, entityName);
    }

    public void formSubmitted(AppUser teamLead, String formRef, String detail, String url) {
        portal.notifyEvent(with(List.of(), teamLead), Event.FORM_SUBMITTED.name(), "Monitoring form awaiting review",
                formRef + ": " + detail, url, teamLead == null ? null : teamLead.getStateName(),
                teamLead == null ? null : teamLead.getOrganisation());
    }

    /** WhatsApp template 4. */
    public void formReturned(AppUser enumerator, String formRef, String comment, String url) {
        if (enumerator == null) return;
        portal.notifyEvent(List.of(enumerator), Event.FORM_RETURNED.name(), "Form returned with comments",
                formRef + ": " + comment, url, enumerator.getStateName(), enumerator.getOrganisation());
        messages.whatsapp(enumerator.getId(), enumerator.getMobile(), "FORM_RETURNED",
                PORTAL + ": Your monitoring form " + formRef + " has been returned for correction. Please check the portal.");
    }

    public void formApproved(AppUser enumerator, AppUser facilitator, String formRef, String detail, String url) {
        portal.notifyEvent(with(enumerator == null ? List.of() : List.of(enumerator), facilitator), Event.FORM_APPROVED.name(),
                "Monitoring form approved", formRef + ": " + detail, url,
                enumerator == null ? null : enumerator.getStateName(), enumerator == null ? null : enumerator.getOrganisation());
    }

    /** WhatsApp template 5. */
    public void reportSubmitted(String stateName, String entityName, String reportLabel, String url) {
        List<AppUser> stateUsers = stateAuthorities(stateName);
        portal.notifyEvent(stateUsers, Event.REPORT_SUBMITTED.name(), "Report submitted",
                reportLabel + " of " + entityName + " is available for review.", url, stateName, entityName);
        for (AppUser u : stateUsers)
            messages.whatsapp(u.getId(), u.getMobile(), "REPORT_SUBMISSION",
                    PORTAL + ": A monitoring report for " + entityName + " has been submitted for review.");
    }

    public void reportReviewed(AppUser facilitator, String stateName, String entityName, String reportLabel, boolean accepted,
            String comment, String url) {
        portal.notifyEvent(with(List.of(), facilitator), accepted ? Event.REPORT_ACCEPTED.name() : Event.REPORT_RETURNED.name(),
                accepted ? "Report accepted" : "Report returned for clarification",
                reportLabel + (accepted ? " has been accepted." : " has been returned: " + nz(comment)), url, stateName, entityName);
    }

    // ------------------------------------------------------------------ helpers

    private static List<AppUser> with(List<AppUser> list, AppUser extra) {
        List<AppUser> out = new ArrayList<>(list);
        if (extra != null && out.stream().noneMatch(u -> Objects.equals(u.getId(), extra.getId()))) out.add(extra);
        return out;
    }

    public static String packages(EntityAssignment a) {
        String p = a.getPackageNos();
        if (p == null || p.isBlank()) return "Not allocated";
        return String.join(" and ", java.util.Arrays.stream(p.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .map(s -> "Package " + s).toList());
    }

    public static String assignmentRef(EntityAssignment a) {
        return a.getId() == null ? "-" : String.format("ASG-%05d", a.getId());
    }

    private static String pw(String body, String password) {
        return body.replace("{{PASSWORD}}", password);
    }

    private String link(String path) {
        return baseUrl + path;
    }

    private static String date(LocalDate d) {
        return d == null ? "-" : d.format(DATE);
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
