package com.thiru.wealthlens.tax.planning.controller;

import com.thiru.wealthlens.shared.web.AdminApi;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureResponse;
import com.thiru.wealthlens.tax.planning.jobs.JobFailureService;
import com.thiru.wealthlens.tax.planning.jobs.JobRunReceipt;
import com.thiru.wealthlens.tax.planning.jobs.TaxJobDirectory;
import com.thiru.wealthlens.tax.planning.jobs.TaxJobListing;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Runs tax jobs on request and exposes their dead letter — the owner's, so {@code SUPER_USER} only (W-336, W-488). */
@AdminApi
@RestController
@RequiredArgsConstructor
public class TaxJobController {

    private final TaxJobDirectory jobs;
    private final JobFailureService failures;

    /** The jobs there are, and which can be run now (W-852). */
    @GetMapping("/jobs")
    @PreAuthorize("hasRole('SUPER_USER')")
    public ResponseEntity<List<TaxJobListing>> list() {
        return ResponseEntity.ok(jobs.list());
    }

    @PostMapping("/jobs/{name}/run")
    @PreAuthorize("hasRole('SUPER_USER')")
    public ResponseEntity<JobRunReceipt> run(@PathVariable String name) {
        return ResponseEntity.ok(jobs.run(name));
    }

    /** Open job refusals, newest first, a page at a time (W-488 C2a). */
    @GetMapping("/jobs/failures")
    @PreAuthorize("hasRole('SUPER_USER')")
    public ResponseEntity<PagedModel<JobFailureResponse>> failures(Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(failures.list(pageable).map(JobFailureResponse::from)));
    }

    /** Dismisses one open job refusal once acted on (W-488 C2a). */
    @DeleteMapping("/jobs/failures/{id}")
    @PreAuthorize("hasRole('SUPER_USER')")
    public ResponseEntity<Void> dismissFailure(@PathVariable String id) {
        return failures.dismiss(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
