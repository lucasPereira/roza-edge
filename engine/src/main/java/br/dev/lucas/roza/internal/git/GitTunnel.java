package br.dev.lucas.roza.internal.git;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Git can discover alternate HTTP object servers independently of redirects.
// Allow CONNECT only to the validated destination. Git still performs TLS verification.
final class GitTunnel implements AutoCloseable {
    private final ServerSocket listener;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final GitRemote remote;

    GitTunnel(GitRemote remote) throws IOException {
        this.remote = remote;
        listener = new ServerSocket(0, 16, InetAddress.ofLiteral("127.0.0.1"));
        workers.execute(this::accept);
    }

    int port() {
        return listener.getLocalPort();
    }

    private void accept() {
        while (!listener.isClosed()) {
            try {
                Socket client = listener.accept();
                workers.execute(() -> connect(client));
            } catch (IOException exception) {
                return;
            }
        }
    }

    private void connect(Socket client) {
        try (client;
                Socket upstream = new Socket(Proxy.NO_PROXY)) {
            client.setSoTimeout(10_000);
            if (!accepts(client.getInputStream())) {
                client.getOutputStream().write("HTTP/1.1 403 Forbidden\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                return;
            }
            upstream.connect(remote.address(), 15_000);
            client.setSoTimeout(0);
            client.getOutputStream()
                    .write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            workers.execute(() -> pipe(client, upstream));
            pipe(upstream, client);
        } catch (IOException ignored) {
            // Closing the tunnel propagates a failed connection to Git.
        }
    }

    private boolean accepts(InputStream input) throws IOException {
        String expected = "CONNECT %s:%d HTTP/1.1\r\n"
                .formatted(remote.uri().getHost(), remote.address().getPort());
        byte[] buffer = new byte[8192];
        int size = 0;
        while (size < buffer.length) {
            int count = input.read(buffer, size, buffer.length - size);
            if (count < 0) {
                return false;
            }
            size += count;
            String request = new String(buffer, 0, size, StandardCharsets.US_ASCII);
            if (request.endsWith("\r\n\r\n")) {
                return request.regionMatches(true, 0, expected, 0, expected.length());
            }
        }
        return false;
    }

    private static void pipe(Socket source, Socket destination) {
        try {
            source.getInputStream().transferTo(destination.getOutputStream());
            destination.shutdownOutput();
        } catch (IOException ignored) {
            // Either side can close the connection.
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
        workers.shutdownNow();
        workers.close();
    }
}
