package com.thiru.wealthlens.testsupport;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

/** The form a file is uploaded with: the file as its {@code file} part, and any fields beside it (W-672). */
public final class UploadForm {

    private final MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();

    private UploadForm() {
    }

    public static UploadForm of(String filename, byte[] file) {
        return of(filename, file, MediaType.APPLICATION_OCTET_STREAM);
    }

    /** A file sent as an Excel workbook, the only type the template upload takes. */
    public static UploadForm ofWorkbook(String filename, byte[] file) {
        return of(filename, file, MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
    }

    private static UploadForm of(String filename, byte[] file, MediaType type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(type);
        UploadForm form = new UploadForm();
        form.parts.add("file", new HttpEntity<>(new ByteArrayResource(file) {
            @Override
            public String getFilename() {
                return filename;
            }
        }, headers));
        return form;
    }

    /** Adds a field; one named twice is sent twice. */
    public UploadForm with(String field, String value) {
        parts.add(field, value);
        return this;
    }

    public MultiValueMap<String, Object> parts() {
        return parts;
    }
}
