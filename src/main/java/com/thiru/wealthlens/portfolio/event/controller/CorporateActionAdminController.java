package com.thiru.wealthlens.portfolio.event.controller;

import com.thiru.wealthlens.portfolio.event.dto.CorporateActionDto;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionPriority;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionResponse;
import com.thiru.wealthlens.portfolio.event.dto.CorporateActionUseResponse;
import com.thiru.wealthlens.portfolio.event.service.CorporateActionService;
import com.thiru.wealthlens.shared.web.AdminApi;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Recording, correcting, ordering, removing and performing corporate actions: an admin's (split from {@code CorporateActionController}, D-855 C6a). */
@RequiredArgsConstructor
@AdminApi
@RestController
public class CorporateActionAdminController {

    private final CorporateActionService corporateActionService;

    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping
    public ResponseEntity<String> addCorporateAction(@Valid @RequestBody CorporateActionDto corporateActionRequest) {

        String message = corporateActionService.addCorporateAction(corporateActionRequest);
        return ResponseEntity.ok(message);
    }

    /** The same entry, answering the action on file (W-934). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PostMapping("/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public CorporateActionResponse record(@Valid @RequestBody CorporateActionDto action) {
        return corporateActionService.record(action);
    }

    /** The same correction, answering the action as it now stands (W-934). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/entries/{id}")
    public CorporateActionResponse correct(@PathVariable String id, @Valid @RequestBody CorporateActionDto correction) {
        return corporateActionService.correct(id, correction);
    }

    /** Whether anything rests on the action; an admin's alone, since it says that somebody holds the stock (W-811). */
    @PreAuthorize("hasRole('SUPER_USER')")
    @GetMapping("/{id}/use")
    public CorporateActionUseResponse use(@PathVariable String id) {
        return corporateActionService.useOf(id);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/{id}")
    public ResponseEntity<String> correctCorporateAction(@PathVariable String id, @Valid @RequestBody CorporateActionDto correction) {

        String message = corporateActionService.correctCorporateAction(id, correction);
        return ResponseEntity.ok(message);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PatchMapping("/{id}")
    public ResponseEntity<String> updateCorporateActionPriority(@PathVariable String id, @Valid @RequestBody CorporateActionPriority priority) {

        String message = corporateActionService.updateCorporateActionPriority(id, priority.priority());
        return ResponseEntity.ok(message);
    }

    @PreAuthorize("hasAnyRole('SUPER_USER')")
    @DeleteMapping("/{id}")
    public void deleteCorporateActions(@PathVariable String id) {
        corporateActionService.deleteCorporateActions(id);
    }

    @PreAuthorize("hasRole('SUPER_USER')")
    @PutMapping("/{id}/perform")
    public ResponseEntity<String> performCorporateAction(@PathVariable String id) {

        String message = corporateActionService.performCorporateAction(id);
        return ResponseEntity.ok(message);
    }

}
