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

/** Everyone's time for a period, on screen and as CSV. Under /api/admin, so admins only. */
@RestController
@RequestMapping("/api/admin")
public class AdminOverviewController {

    private final OverviewService overview;

    public AdminOverviewController(OverviewService overview) {
        this.overview = overview;
    }

    @GetMapping("/overview")
    public OverviewService.Overview overview(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return overview.overview(Period.of(from, to));
    }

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
