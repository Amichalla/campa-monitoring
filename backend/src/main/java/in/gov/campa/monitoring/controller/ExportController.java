package in.gov.campa.monitoring.controller;

import in.gov.campa.monitoring.dto.ApiResponse;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import in.gov.campa.monitoring.dto.InspectionDto;
import in.gov.campa.monitoring.jpa.Attachment;
import in.gov.campa.monitoring.jpa.Inspection;
import in.gov.campa.monitoring.repository.AttachmentRepository;
import in.gov.campa.monitoring.security.CurrentUser;
import in.gov.campa.monitoring.service.ExportService;
import in.gov.campa.monitoring.service.InspectionService;
import in.gov.campa.monitoring.validation.FieldMath;

/** REST controller for Export operations. */
@RestController
public class ExportController {
    private static final MediaType XLSX = MediaType
            .parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ExportService export;
    private final CurrentUser current;
    private final InspectionService inspections;
    private final AttachmentRepository attachments;
    private final FileController files;
    private final ObjectMapper mapper;

    /**
     * Creates the export controller and initializes document generation dependencies.
     */
    public ExportController(ExportService export, CurrentUser current, InspectionService inspections,
            AttachmentRepository attachments, FileController files, ObjectMapper mapper) {
        this.export = export;
        this.current = current;
        this.inspections = inspections;
        this.attachments = attachments;
        this.files = files;
        this.mapper = mapper;
    }

    /** Generic: the Angular data table posts whatever it shows (columns + rows + optional pivot). */
    @PostMapping("/api/export/xlsx")
    public ResponseEntity<?> xlsx(@RequestBody ExportService.TableExport t) throws IOException {
        try {
            current.get();
            return file(export.xlsx(t), name(t.title(), "xlsx"), XLSX);
        } catch (Exception ex) {
            return ApiResponse.fail("ExportController.xlsx", ex);
        }
    }

    /** Handles the pdf operation. */
    @PostMapping("/api/export/pdf")
    public ResponseEntity<?> pdf(@RequestBody ExportService.TableExport t) {
        try {
            current.get();
            return file(export.tablePdf(t), name(t.title(), "pdf"), MediaType.APPLICATION_PDF);
        } catch (Exception ex) {
            return ApiResponse.fail("ExportController.pdf", ex);
        }
    }

    /** Handles the inspections xlsx operation. */
    @GetMapping("/api/export/inspections.xlsx")
    @Transactional(readOnly = true)
    public ResponseEntity<?> inspectionsXlsx(@RequestParam(required = false) Inspection.Status status,
            @RequestParam(required = false) Long activityId, @RequestParam(required = false) String state)
            throws IOException {
        try {
            var list = inspections.list(current.get(), new InspectionService.Filter(status, activityId, state, null));
            List<ExportService.Column> cols = List.of(col("code", "Code"), col("activity", "Activity"),
                    col("site", "Site"), col("state", "State"), col("division", "Division"), col("finYear", "FY"),
                    col("status", "Status"), col("score", "Score"), col("grade", "Grade"), col("inspector", "Inspector"),
                    col("teamLead", "Team Lead"), col("facilitator", "Facilitator"), col("photos", "Photos"),
                    col("lat", "Latitude"), col("lng", "Longitude"), col("submitted", "Submitted"));
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Inspection i : list) {
                InspectionDto d = InspectionDto.of(i, mapper, false);
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("code", d.code());
                r.put("activity", d.activityName());
                r.put("site", d.siteName());
                r.put("state", d.stateName());
                r.put("division", d.divisionName());
                r.put("finYear", d.finYear());
                r.put("status", d.status().name());
                r.put("score", d.score());
                r.put("grade", d.grade());
                r.put("inspector", d.inspectorName());
                r.put("teamLead", d.teamLeadName());
                r.put("facilitator", d.facilitatorName());
                r.put("photos", d.photoCount());
                r.put("lat", d.latitude());
                r.put("lng", d.longitude());
                r.put("submitted", d.submittedAt() == null ? null : d.submittedAt().toString());
                rows.add(r);
            }
            var pivot = new ExportService.Pivot(List.of("activity"), List.of("status"),
                    List.of(new ExportService.ValueField("code", "count"), new ExportService.ValueField("score", "average")));
            return file(export.xlsx(new ExportService.TableExport("Site Inspections", cols, rows, pivot, true)),
                    "inspections.xlsx", XLSX);
        } catch (Exception ex) {
            return ApiResponse.fail("ExportController.inspectionsXlsx", ex);
        }
    }

    /** Handles the inspection pdf operation. */
    @GetMapping("/api/export/inspections/{id}.pdf")
    @Transactional(readOnly = true)
    public ResponseEntity<?> inspectionPdf(@PathVariable Long id) throws IOException {
        try {
            Inspection i = inspections.getVisible(current.get(), id);
            boolean tpme = current.get().getRole().isTpme();
            InspectionDto d = InspectionDto.of(i, mapper, true, current.get().getRole());
            List<ExportService.PdfBlock> blocks = new ArrayList<>();
            blocks.add(new ExportService.PdfBlock("Inspection details", null, List.of(
                    kv("Code", d.code()), kv("Activity", d.activityName()), kv("Site", d.siteName()),
                    kv("State / Division", Objects.toString(d.stateName(), "-") + " / " + Objects.toString(d.divisionName(), "-")),
                    kv("Financial year", d.finYear()), kv("GPS", d.latitude() == null ? "-" : d.latitude() + ", " + d.longitude()),
                    kv("Inspector", d.inspectorName()), kv("Team Lead", d.teamLeadName()), kv("Facilitator", d.facilitatorName()),
                    kv("Status", d.status().name()), kv("Score / Grade", d.score() == null ? "-" : d.score() + " / 5 (" + d.grade() + ")"),
                    kv("Form", d.formName() + " v" + d.formVersion())), null, null));
            if (d.work() != null) {
                var w = d.work();
                blocks.add(new ExportService.PdfBlock("APO work (PARIVESH CAMPA)", null, List.of(
                        kv("Work ID", w.workCode()), kv("Head", w.mainName()), kv("Major head", w.majorheadName()),
                        kv("Work type", w.workTypeName()), kv("Division", w.divisionName()),
                        tpme ? kv("Physical target", w.approvedPhysical() + " " + Objects.toString(w.unitHeading(), ""))
                                : kv("Approved / carried out", w.approvedPhysical() + " / " + w.carriedOut() + " " + Objects.toString(w.unitHeading(), "")),
                        tpme ? kv("Activities", String.valueOf(w.activityCount()))
                                : kv("Fund approved / utilised (Rs)", w.fundNational() + " / " + w.utilisedFund()),
                        kv("Work weightage", String.valueOf(w.weight()))), null, null));
            }
            if (d.composite() != null) {
                List<String[]> ckv = new ArrayList<>();
                d.composite().path("components").fields().forEachRemaining(x -> ckv.add(kv(x.getKey() + " (weight "
                        + d.composite().path("weights").path(x.getKey()).asText() + ")", x.getValue().isNull() ? "-" : x.getValue().asText() + " / 5")));
                ckv.add(kv("Composite", d.composite().path("composite").asText("-") + " / 5 (" + d.composite().path("grade").asText("-") + ")"));
                d.composite().path("flags").forEach(fl -> ckv.add(kv("Red flag", fl.asText())));
                blocks.add(new ExportService.PdfBlock("Composite score", null, ckv, null, null));
            }
            JsonNode schema = inspections.schemaOf(i);
            JsonNode a = d.answers() == null ? mapper.createObjectNode() : d.answers();
            for (JsonNode s : schema.path("sections")) {
                List<String[]> kvs = new ArrayList<>();
                List<Path> imgs = new ArrayList<>();
                JsonNode tableNode = null;
                if (s.path("repeatable").asBoolean(false)) {
                    JsonNode rows = a.path(s.path("key").asText());
                    List<JsonNode> cols = new ArrayList<>();
                    s.path("fields").forEach(f -> { if (!"heading".equals(f.path("type").asText())) cols.add(f); });
                    var outRows = mapper.createArrayNode();
                    if (rows.isArray()) for (JsonNode row : rows) {
                        var o = outRows.addObject();
                        for (JsonNode f : cols) o.put(f.path("key").asText(), cellText(f, row.path(f.path("key").asText()), row, a, imgs));
                    }
                    if (outRows.isEmpty()) kvs.add(kv("Rows", "None added"));
                    else if (cols.size() <= 6) {
                        var t = mapper.createObjectNode();
                        var tc = t.putArray("columns");
                        for (JsonNode f : cols) tc.addObject().put("key", f.path("key").asText()).put("label", f.path("label").asText());
                        t.set("rows", outRows);
                        tableNode = t;
                    } else {
                        for (int r = 0; r < outRows.size(); r++)
                            for (JsonNode f : cols)
                                kvs.add(kv("#" + (r + 1) + " " + f.path("label").asText(), outRows.get(r).path(f.path("key").asText()).asText()));
                    }
                    blocks.add(new ExportService.PdfBlock(s.path("title").asText(), null, kvs, tableNode, imgs));
                    continue;
                }
                for (JsonNode f : s.path("fields")) {
                    String key = f.path("key").asText();
                    String type = f.path("type").asText();
                    JsonNode v = a.path(key);
                    if (type.equals("heading")) continue;
                    if (type.equals("photo") || type.equals("file") || type.equals("signature") || type.equals("interval_photo")) {
                        kvs.add(kv(f.path("label").asText(), cellText(f, v, null, a, imgs)));
                        continue;
                    }
                    if (type.equals("table")) {
                        if (v.isArray() && v.size() > 0) {
                            var t = mapper.createObjectNode();
                            t.set("columns", f.path("columns"));
                            t.set("rows", v);
                            tableNode = t;
                        }
                        continue;
                    }
                    if (type.equals("score")) {
                        JsonNode sb = d.scoreBreakdown() == null ? null : d.scoreBreakdown().path("indicators");
                        String val = "-";
                        if (sb != null) for (JsonNode x : sb) if (key.equals(x.path("key").asText()) && !x.path("score").isNull())
                            val = x.path("score").asText() + " / 5";
                        kvs.add(kv(f.path("label").asText(), val));
                        continue;
                    }
                    kvs.add(kv(f.path("label").asText(), display(v)));
                }
                blocks.add(new ExportService.PdfBlock(s.path("title").asText(), null, kvs, tableNode, imgs));
            }
            if (d.reviewComment() != null) blocks.add(new ExportService.PdfBlock("Review comment",
                    "<p>" + esc(d.reviewComment()) + "</p>", null, null, null));
            byte[] pdf = export.documentPdf("Site Inspection Report", d.code() + " - " + d.siteName(), null, blocks, null);
            return file(pdf, d.code() + ".pdf", MediaType.APPLICATION_PDF);
        } catch (Exception ex) {
            return ApiResponse.fail("ExportController.inspectionPdf", ex);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Text for one answer in the PDF; attachments are counted and the first few images collected. */
    private String cellText(JsonNode f, JsonNode v, JsonNode row, JsonNode answers, List<Path> imgs) {
        String type = f.path("type").asText();
        if (type.equals("photo") || type.equals("file") || type.equals("signature") || type.equals("interval_photo")) {
            List<Long> ids = new ArrayList<>();
            FieldMath.collectFileIds(v, ids);
            if (!ids.isEmpty())
                for (Attachment att : attachments.findByIdIn(ids)) {
                    if (imgs.size() >= 6) break;
                    if (att.getContentType() != null && att.getContentType().startsWith("image/")) imgs.add(files.pathOf(att));
                }
            if (type.equals("interval_photo")) {
                Double len = FieldMath.length(f, v, row, answers);
                int need = FieldMath.points(f, len).size();
                return len == null ? ids.size() + " photo(s)"
                        : fmt(len) + " m, every " + fmt(FieldMath.interval(f, len)) + " m - " + ids.size() + " / " + need + " photo(s)";
            }
            return ids.size() + " file(s)";
        }
        if (type.equals("formula") && !v.isNull() && !v.isMissingNode())
            return v.asText() + (f.hasNonNull("unit") ? " " + f.path("unit").asText() : "");
        return display(v);
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
    /** Provides the read helper used by this controller. */

    private JsonNode read(String s) {
        try {
            return s == null || s.isBlank() ? null : mapper.readTree(s);
        } catch (Exception e) {
            return null;
        }
    }
    /** Provides the display helper used by this controller. */

    private static String display(JsonNode v) {
        if (v == null || v.isMissingNode() || v.isNull()) return "-";
        if (v.isBoolean()) return v.asBoolean() ? "Yes" : "No";
        if (v.isArray()) {
            List<String> parts = new ArrayList<>();
            v.forEach(x -> parts.add(x.isValueNode() ? x.asText() : x.toString()));
            return String.join(", ", parts);
        }
        if (v.isObject() && v.has("lat")) return v.path("lat").asText() + ", " + v.path("lng").asText();
        return v.isValueNode() ? v.asText() : v.toString();
    }
    /** Provides the kv helper used by this controller. */

    private static String[] kv(String k, String v) {
        return new String[] { k, v == null || v.isBlank() ? "-" : v };
    }
    /** Provides the col helper used by this controller. */

    private static ExportService.Column col(String k, String l) {
        return new ExportService.Column(k, l);
    }
    /** Provides the esc helper used by this controller. */

    private static String esc(String s) {
        return org.springframework.web.util.HtmlUtils.htmlEscape(s == null ? "" : s);
    }
    /** Provides the name helper used by this controller. */

    private static String name(String title, String ext) {
        String base = (title == null || title.isBlank() ? "export" : title).replaceAll("[^A-Za-z0-9-_]+", "_");
        return base + "." + ext;
    }
    /** Provides the file helper used by this controller. */

    private static ResponseEntity<byte[]> file(byte[] data, String filename, MediaType type) {
        return ResponseEntity.ok().contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(data);
    }
}
