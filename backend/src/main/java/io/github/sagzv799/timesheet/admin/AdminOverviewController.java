package io.github.sagzv799.timesheet.admin;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Everyone's time for a period, on screen and as CSV. Under /api/admin, so admins only. */
@Tag(name = "Admin: overview and export", description = "Everyone's time for a period.")
@RestController
@RequestMapping("/api/admin")
public class AdminOverviewController {

    private final OverviewService overview;

    public AdminOverviewController(OverviewService overview) {
        this.overview = overview;
    }

    @Operation(summary = "Everyone's time for a period", description = "People by weeks, with minutes and status per week, totals, and `overdue` for a week that's over and still not submitted (not counted for deactivated people, or for weeks before someone first signed in). Only days inside the period count. Active people, plus anyone deactivated who logged time in it. Refusals: 400 `bad_period` (missing, or `to` before `from`), `period_too_long` (over 27 weeks).")
    @GetMapping("/overview")
    public OverviewService.Overview overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return overview.overview(Period.of(from, to));
    }

    @Operation(summary = "Export a period as CSV", description = "One row per week, person and project: `week_start, person, email, project_code, project_name, client, billable, hours, week_status`. UTF-8 with a byte-order mark, RFC 4180 quoting, CRLF line ends; text that a spreadsheet would run as a formula starts with `'`. Same period rules as the overview.")
    @ApiResponse(responseCode = "200", description = "The CSV, as a download.", content = @Content(mediaType = "text/csv", schema = @Schema(type = "string")))
    @GetMapping("/export.csv")
    public ResponseEntity<byte[]> export(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        Period period = Period.of(from, to);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("timesheet-" + period.from() + "-to-" + period.to() + ".csv").build().toString())
                // Names and hours: not for shared caches, and always fresh.
                .cacheControl(CacheControl.noStore())
                .body(overview.exportCsv(period));
    }
}
