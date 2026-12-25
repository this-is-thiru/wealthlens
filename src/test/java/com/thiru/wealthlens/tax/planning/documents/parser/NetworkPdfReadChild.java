package com.thiru.wealthlens.tax.planning.documents.parser;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/** A child that tries to resolve a name and to open a socket, and reports what happened (W-131f's tests of {@link IsolatedPdfRead}). */
public final class NetworkPdfReadChild {

    private NetworkPdfReadChild() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        String lookup;
        try {
            InetAddress.getByName("example.com");
            lookup = "resolved";
        } catch (UnknownHostException e) {
            lookup = "UnknownHostException";
        }
        String socket;
        try (Socket opened = new Socket()) {
            opened.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {(byte) 192, 0, 2, 1}), 80), 3_000);
            socket = "connected";
        } catch (SocketTimeoutException e) {
            socket = "timed out";
        } catch (IOException e) {
            socket = "refused: " + e.getClass().getSimpleName();
        }
        reply("{\"outcome\":\"READ\",\"pages\":0,\"words\":[],\"reason\":\"lookup=" + lookup + " socket=" + socket + "\"}");
    }

    static void reply(String json) throws IOException {
        try (OutputStream out = new FileOutputStream(FileDescriptor.out)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }
}
