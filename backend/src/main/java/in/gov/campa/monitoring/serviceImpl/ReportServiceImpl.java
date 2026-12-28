package in.gov.campa.monitoring.serviceImpl;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import in.gov.campa.monitoring.constant.PackageStatus;
import in.gov.campa.monitoring.constant.ReportEnums.ReportStatus;
import in.gov.campa.monitoring.constant.ReportEnums.ReportType;
import in.gov.campa.monitoring.dto.ReportDto;
import in.gov.campa.monitoring.dto.ReportUploadRequest;
import in.gov.campa.monitoring.dto.ReviewRequest;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.AppUser;
import in.gov.campa.monitoring.jpa.Attachment;
import in.gov.campa.monitoring.jpa.FormalReport;
import in.gov.campa.monitoring.jpa.MonitoringPackage;
import in.gov.campa.monitoring.repository.AttachmentRepository;
import in.gov.campa.monitoring.repository.FormalReportRepository;
import in.gov.campa.monitoring.repository.MonitoringPackageRepository;
import in.gov.campa.monitoring.security.MonitoringAccess;
import in.gov.campa.monitoring.service.PackageEventService;
import in.gov.campa.monitoring.service.ReportService;

/**
 * Formal reports (scanned PDFs): Mid-term/Half-yearly after online submission, Final after Mid-term approval.
 * Each upload is a new version reviewed by the State; approval makes it visible to National and Final approval closes
 * the package automatically (BRD §4.7-4.8).
 */
@Service
public class ReportServiceImpl implements ReportService {
    public static final long MAX_PDF_BYTES = 50L * 1024 * 1024;

    private final FormalReportRepository reports;
    private final MonitoringPackageRepository packages;
    private final AttachmentRepository attachments;
    private final MonitoringAccess access;
    private final MonitoringMapper mapper;
    private final PackageEventService events;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private in.gov.campa.monitoring.service.PortalNotifier notifier;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy
    private in.gov.campa.monitoring.repository.UserRepository users;

    public ReportServiceImpl(FormalReportRepository reports, MonitoringPackageRepository packages, AttachmentRepository attachments,
            MonitoringAccess access, MonitoringMapper mapper, PackageEventService events) {
        this.reports = reports;
        this.packages = packages;
        this.attachments = attachments;
        this.access = access;
        this.mapper = mapper;
        this.events = events;
    }

    @Transactional
    @Override
    public ReportDto upload(AppUser u, Long packageId, ReportUploadRequest r) {
        MonitoringPackage p = loadPackage(packageId);
        access.requireEntityHolder(u, p);
        access.requireWritable(p);
        ReportType type = parseType(r.type());
        if (!p.getStatus().locationsRevealed() || p.getStatus().ordinal() < PackageStatus.ONLINE_SUBMITTED.ordinal())
            throw ApiException.badRequest("Formal reports can be uploaded after the final online submission");
        FormalReport current = reports.findByPackageIdAndTypeOrderByVersionDesc(packageId, type).stream().findFirst().orElse(null);
        if (current != null && current.getStatus() != ReportStatus.RETURNED)
            throw ApiException.badRequest(type.getLabel() + " v" + current.getVersion() + " is "
                    + (current.getStatus() == ReportStatus.APPROVED ? "already approved" : "under State review")
                    + " - it can be replaced only if the State/UT returns it");

        Attachment a = attachments.findById(r.attachmentId()).orElseThrow(() -> ApiException.notFound("Uploaded file"));
        boolean pdf = "application/pdf".equalsIgnoreCase(a.getContentType())
                || (a.getFileName() != null && a.getFileName().toLowerCase().endsWith(".pdf"));
        if (!pdf) throw ApiException.badRequest("Formal reports must be scanned PDF files");
        if (a.getSizeBytes() > MAX_PDF_BYTES) throw ApiException.badRequest("PDF must be 50 MB or smaller");

        int version = current == null ? 1 : current.getVersion() + 1;
        FormalReport fr = new FormalReport();
        fr.setPackageId(packageId);
        fr.setType(type);
        fr.setVersion(version);
        fr.setAttachmentId(a.getId());
        fr.setFileName(a.getFileName());
        fr.setSizeBytes(a.getSizeBytes());
        fr.setUploadedByName(u.getFullName());
        fr = reports.save(fr);

        p.setStatus(deriveStatus(packageId));
        p.setUpdatedAt(Instant.now());
        events.record(packageId, null, type.name() + "_UPLOADED", type.getLabel() + " v" + version + " (" + a.getFileName() + ")", u);
        // Portal + WhatsApp template 5 to the State/UT Authority.
        notifier.reportSubmitted(p.getStateName(), p.getEntityName(), type.getLabel() + " v" + version + " ("
                + MonitoringMapper.packageLabel(p.getPackageNo()) + ")", "/packages/" + p.getId());
        return mapper.report(fr, p);
    }

    @Transactional
    @Override
    public ReportDto review(AppUser u, Long reportId, ReviewRequest r) {
        FormalReport fr = reports.findById(reportId).orElseThrow(() -> ApiException.notFound("Report"));
        MonitoringPackage p = loadPackage(fr.getPackageId());
        access.requireStateReviewer(u, p);
        access.requireWritable(p);
        if (fr.getStatus() != ReportStatus.UPLOADED) throw ApiException.badRequest("Report has already been reviewed");
        int latest = reports.findByPackageIdAndTypeOrderByVersionDesc(p.getId(), fr.getType()).get(0).getVersion();
        if (fr.getVersion() != latest) throw ApiException.badRequest("Only the latest version can be reviewed");

        String action = r.action() == null ? "" : r.action().trim().toUpperCase();
        String remarks = r.remarks() == null ? null : r.remarks().trim();
        switch (action) {
            case "APPROVE" -> {
                if (!Boolean.TRUE.equals(r.confirmed())) throw ApiException.badRequest("Please confirm the approval declaration");
                fr.setStatus(ReportStatus.APPROVED);
            }
            case "RETURN" -> {
                if (remarks == null || remarks.length() < 5) throw ApiException.badRequest("Remarks are mandatory when returning a report");
                fr.setStatus(ReportStatus.RETURNED);
            }
            default -> throw ApiException.badRequest("Action must be APPROVE or RETURN");
        }
        fr.setRemarks(remarks);
        fr.setReviewedByName(u.getFullName());
        fr.setReviewedAt(Instant.now());
        reports.flush();
        p.setStatus(deriveStatus(p.getId()));
        p.setUpdatedAt(Instant.now());
        events.record(p.getId(), null, fr.getType().name() + "_" + fr.getStatus().name(),
                fr.getType().getLabel() + " v" + fr.getVersion() + (remarks == null || remarks.isBlank() ? "" : ": " + remarks), u);
        notifier.reportReviewed(p.getEntityUserId() == null ? null : users.findById(p.getEntityUserId()).orElse(null), p.getStateName(),
                p.getEntityName(), fr.getType().getLabel() + " v" + fr.getVersion(), fr.getStatus() == ReportStatus.APPROVED, remarks,
                "/packages/" + p.getId());
        events.notifyParties(p, false, true, fr.getType().getLabel() + " " + fr.getStatus().name().toLowerCase(),
                p.getStateName() + " " + (fr.getStatus() == ReportStatus.APPROVED ? "approved" : "returned") + " "
                        + fr.getType().getLabel() + " v" + fr.getVersion() + (remarks == null || remarks.isBlank() ? "" : " - " + remarks));

        if (p.getStatus() == PackageStatus.FINAL_APPROVED) {
            p.setStatus(PackageStatus.CLOSED);
            p.setClosedAt(Instant.now());
            events.record(p.getId(), null, "PACKAGE_CLOSED", "Closed automatically on Final Report approval", null);
        }
        return mapper.report(fr, p);
    }

    @Transactional(readOnly = true)
    @Override
    public List<ReportDto> approved(AppUser u) {
        List<MonitoringPackage> visible = access.visiblePackages(u);
        if (visible.isEmpty()) return List.of();
        Map<Long, MonitoringPackage> byId = visible.stream().collect(Collectors.toMap(MonitoringPackage::getId, Function.identity()));
        return reports.findByStatusAndPackageIdInOrderByReviewedAtDesc(ReportStatus.APPROVED, byId.keySet()).stream()
                .map(r -> mapper.report(r, byId.get(r.getPackageId()))).toList();
    }

    @Override
    public PackageStatus deriveStatus(Long packageId) {
        FormalReport fin = reports.findByPackageIdAndTypeOrderByVersionDesc(packageId, ReportType.FINAL).stream().findFirst().orElse(null);
        if (fin != null) {
            return switch (fin.getStatus()) {
                case APPROVED -> PackageStatus.FINAL_APPROVED;
                case UPLOADED -> PackageStatus.FINAL_UPLOADED;
                case RETURNED -> PackageStatus.FINAL_RETURNED;
            };
        }
        FormalReport mid = reports.findByPackageIdAndTypeOrderByVersionDesc(packageId, ReportType.MID_TERM).stream().findFirst().orElse(null);
        if (mid == null) return PackageStatus.ONLINE_SUBMITTED;
        return switch (mid.getStatus()) {
            case APPROVED -> PackageStatus.MID_TERM_APPROVED;
            case UPLOADED -> PackageStatus.MID_TERM_UPLOADED;
            case RETURNED -> PackageStatus.MID_TERM_RETURNED;
        };
    }

    @Override
    public List<String> reportActions(AppUser u, MonitoringPackage p) {
        if (p.getStatus().readOnly() || p.getStatus().ordinal() < PackageStatus.ONLINE_SUBMITTED.ordinal()) return List.of();
        List<String> out = new java.util.ArrayList<>();
        for (ReportType t : ReportType.values()) {
            FormalReport cur = reports.findByPackageIdAndTypeOrderByVersionDesc(p.getId(), t).stream().findFirst().orElse(null);
            boolean holder = u.getRole() == in.gov.campa.monitoring.constant.Role.FACILITATOR && u.getId().equals(p.getEntityUserId());
            if (holder && (cur == null || cur.getStatus() == ReportStatus.RETURNED)) out.add("UPLOAD_" + t.name());
            if (cur != null && cur.getStatus() == ReportStatus.UPLOADED && u.getRole() == in.gov.campa.monitoring.constant.Role.STATE_REVIEWER
                    && access.canView(u, p) && !out.contains("REVIEW")) out.add("REVIEW");
        }
        return out;
    }

    private MonitoringPackage loadPackage(Long id) {
        return packages.findById(id).orElseThrow(() -> ApiException.notFound("Package"));
    }

    private static ReportType parseType(String t) {
        try {
            return ReportType.valueOf(t.trim().toUpperCase());
        } catch (RuntimeException e) {
            throw ApiException.badRequest("Report type must be MID_TERM or FINAL");
        }
    }
}
