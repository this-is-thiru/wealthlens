package com.thiru.wealthlens.tax.planning.documents.parser;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A child that tries to read the application's environment through /proc (W-131f's tests of {@link IsolatedPdfRead}). */
public final class ParentEnvironPdfReadChild {

    private ParentEnvironPdfReadChild() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        long parent = ProcessHandle.current().parent().orElseThrow().pid();
        String seen;
        try {
            Files.readAllBytes(Path.of("/proc/" + parent + "/environ"));
            seen = "READ";
        } catch (AccessDeniedException e) {
            seen = "DENIED";
        }
        reply("{\"outcome\":\"READ\",\"pages\":0,\"words\":[],\"reason\":\"" + seen + "\"}");
    }

    static void reply(String json) throws IOException {
        try (OutputStream out = new FileOutputStream(FileDescriptor.out)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }
}
