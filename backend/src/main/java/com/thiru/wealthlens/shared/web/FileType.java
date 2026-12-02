package com.thiru.wealthlens.shared.web;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;

/** The kinds of file the app answers, each with the extension its name ends in and the media type it is sent as. */
@Getter
@RequiredArgsConstructor
public enum FileType {
    XLSX(".xlsx", MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));

    private final String extension;
    private final MediaType mediaType;
}
