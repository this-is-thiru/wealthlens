package com.thiru.wealthlens.shared.web;

import lombok.experimental.UtilityClass;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

/** A file answered as a download, so a browser saves it under its own name instead of showing it. */
@UtilityClass
public class Attachments {

    public static ResponseEntity<InputStreamResource> answer(FileStream file) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + file.fileName())
                .contentType(file.fileType().getMediaType())
                .body(file.content());
    }
}
