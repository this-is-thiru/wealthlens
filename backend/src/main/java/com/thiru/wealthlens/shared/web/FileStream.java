package com.thiru.wealthlens.shared.web;

import org.springframework.core.io.InputStreamResource;

/** A file a route answers as a download: its name, its bytes and its kind. */
public record FileStream(String fileName, InputStreamResource content, FileType fileType) {
}
