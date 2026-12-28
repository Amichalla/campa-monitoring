package in.gov.campa.monitoring.controller;

import in.gov.campa.monitoring.dto.ApiResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import in.gov.campa.monitoring.config.AppProperties;
import in.gov.campa.monitoring.exception.ApiException;
import in.gov.campa.monitoring.jpa.Attachment;
import in.gov.campa.monitoring.repository.AttachmentRepository;
import in.gov.campa.monitoring.security.CurrentUser;

/** REST controller for File operations. */
@RestController
public class FileController {
    /** Provides the set.of helper used by this controller. */
    private static final Set<String> ALLOWED = Set.of("jpg", "jpeg", "png", "webp", "gif", "heic", "pdf", "kml",
            "kmz", "geojson", "doc", "docx", "xls", "xlsx", "csv", "mp4", "mov", "m4v", "webm", "mp3", "m4a", "wav",
            "ogg", "zip", "ppt", "pptx", "txt", "odt", "ods", "odp", "rtf");

    private final AttachmentRepository attachments;
    private final CurrentUser current;
    private final Path root;

    /**
     * Creates the file controller and prepares the configured upload directory.
     */
    public FileController(AttachmentRepository attachments, CurrentUser current, AppProperties props) throws IOException {
        this.attachments = attachments;
        this.current = current;
        this.root = Path.of(props.uploadDir()).toAbsolutePath().normalize();
        Files.createDirectories(root);
    }

    /** Handles the upload operation. */
    @PostMapping("/api/files")
    @Transactional
    public ResponseEntity<ApiResponse<Attachment>> upload(@RequestParam("file") MultipartFile file,
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude,
            @RequestParam(required = false) String capturedAt,
            @RequestParam(required = false) String caption,
            @RequestParam(required = false) String credit,
            @RequestParam(required = false, defaultValue = "false") boolean publicFile) throws IOException {
        try {
            var me = current.get();
            if (file.isEmpty()) throw ApiException.badRequest("Empty file");
            String original = StringUtils.cleanPath(file.getOriginalFilename() == null ? "file" : file.getOriginalFilename());
            String ext = StringUtils.getFilenameExtension(original);
            ext = ext == null ? "" : ext.toLowerCase(Locale.ROOT);
            if (!ALLOWED.contains(ext)) throw ApiException.badRequest("File type ." + ext + " is not allowed");
            String stored = UUID.randomUUID() + "." + ext;
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, root.resolve(stored), StandardCopyOption.REPLACE_EXISTING);
            }
            Attachment a = new Attachment();
            a.setFileName(original.length() > 200 ? original.substring(original.length() - 200) : original);
            a.setContentType(file.getContentType());
            a.setSizeBytes(file.getSize());
            a.setStoredName(stored);
            a.setLatitude(latitude);
            a.setLongitude(longitude);
            a.setCaption(caption);
            a.setCredit(credit);
            a.setPublicFile(publicFile);
            a.setUploadedById(me.getId());
            if (capturedAt != null && !capturedAt.isBlank()) {
                try {
                    a.setCapturedAt(Instant.parse(capturedAt));
                } catch (Exception ignored) {
                    a.setCapturedAt(Instant.now());
                }
            }
            return ApiResponse.ok(attachments.save(a));
        } catch (Exception ex) {
            return ApiResponse.fail("FileController.upload", ex);
        }
    }

    /** Handles the download operation. */
    @GetMapping("/api/files/{id}")
    public ResponseEntity<?> download(@PathVariable Long id) {
        try {
            current.get();
            return serve(find(id));
        } catch (Exception ex) {
            return ApiResponse.fail("FileController.download", ex);
        }
    }

    /** Handles the public download operation. */
    @GetMapping("/api/public/files/{id}")
    public ResponseEntity<?> publicDownload(@PathVariable Long id) {
        try {
            Attachment a = find(id);
            if (!a.isPublicFile()) throw ApiException.notFound("File");
            return serve(a);
        } catch (Exception ex) {
            return ApiResponse.fail("FileController.publicDownload", ex);
        }
    }

    /** Handles the meta operation. */
    @GetMapping("/api/files/{id}/meta")
    public ResponseEntity<ApiResponse<Attachment>> meta(@PathVariable Long id) {
        try {
            current.get();
            return ApiResponse.ok(find(id));
        } catch (Exception ex) {
            return ApiResponse.fail("FileController.meta", ex);
        }
    }

    /** Handles the mark public operation. */
    @Transactional
    public void markPublic(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        attachments.findByIdIn(ids).forEach(a -> a.setPublicFile(true));
    }
    /** Handles the path of operation. */

    public Path pathOf(Attachment a) {
        return root.resolve(a.getStoredName());
    }
    /** Provides the find helper used by this controller. */

    private Attachment find(Long id) {
        return attachments.findById(id).orElseThrow(() -> ApiException.notFound("File"));
    }
    /** Provides the serve helper used by this controller. */

    private ResponseEntity<Resource> serve(Attachment a) {
        Path p = pathOf(a);
        if (!Files.exists(p)) throw ApiException.notFound("File");
        MediaType type;
        try {
            type = a.getContentType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(a.getContentType());
        } catch (Exception e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        boolean inline = type.getType().equals("image") || type.equals(MediaType.APPLICATION_PDF)
                || type.getType().equals("video");
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=86400")
                .header(HttpHeaders.CONTENT_DISPOSITION, (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                        .filename(a.getFileName()).build().toString())
                .body(new FileSystemResource(p));
    }
}
