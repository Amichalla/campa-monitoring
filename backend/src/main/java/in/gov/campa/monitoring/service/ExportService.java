package in.gov.campa.monitoring.service;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Excel (with native pivot table) and PDF generation shared by every module.
 */
public interface ExportService {

    record Column(String key, String label) {
    }

    record ValueField(String key, String fn) {
    }

    record Pivot(List<String> rows, List<String> cols, List<ValueField> values) {
    }

    record TableExport(String title, List<Column> columns, List<Map<String, Object>> rows, Pivot pivot, Boolean landscape) {
    }

    record PdfBlock(String heading, String html, List<String[]> keyValues, JsonNode table, List<Path> images) {
    }

    byte[] xlsx(TableExport t) throws IOException;

    byte[] tablePdf(TableExport t);

    /**
     * Rich document PDF (inspection reports, newsletter issues).
     */
    byte[] documentPdf(String title, String subtitle, Color accent, List<PdfBlock> blocks, Path cover);
}
