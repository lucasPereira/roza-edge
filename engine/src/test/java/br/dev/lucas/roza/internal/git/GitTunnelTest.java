package br.dev.lucas.roza.internal.git;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(10)
class GitTunnelTest {
    private static final InetAddress LOOPBACK = InetAddress.ofLiteral("127.0.0.1");

    @Test
    void gitRoutesNetworkCommandsThroughTheConfiguredTunnel(@TempDir Path directory) {
        Git git = new Git(directory);

        UncheckedIOException refused = assertThrows(
                UncheckedIOException.class,
                () -> git.remote(remote(443), "ls-remote", "https://different.invalid/project.git"));

        assertTrue(refused.getMessage().contains("403"), refused::getMessage);
    }

    @Test
    void sendsBothDirectionsOfTheByteStreamOnlyToThePinnedAddress() throws IOException {
        try (ServerSocket target = new ServerSocket(0, 1, LOOPBACK);
                GitTunnel tunnel = new GitTunnel(remote(target.getLocalPort()));
                Socket client = new Socket(LOOPBACK, tunnel.port())) {
            String request = "CONNECT example.org:%d HTTP/1.1\r\n\r\n".formatted(target.getLocalPort());
            client.getOutputStream().write(request.getBytes(US_ASCII));
            String expected = "HTTP/1.1 200 Connection Established\r\n\r\n";
            assertEquals(expected, new String(client.getInputStream().readNBytes(expected.length()), US_ASCII));
            try (Socket server = target.accept()) {
                client.getOutputStream().write(7);
                assertEquals(7, server.getInputStream().read());
                server.getOutputStream().write(9);
                assertEquals(9, client.getInputStream().read());
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONNECT 127.0.0.1:443", "CONNECT example.org:80", "GET http://example.org/"})
    void rejectsUnexpectedOriginsAndPlainHttp(String request) throws IOException {
        try (GitTunnel tunnel = new GitTunnel(remote(443));
                Socket client = new Socket(LOOPBACK, tunnel.port())) {
            client.getOutputStream()
                    .write("%s HTTP/1.1\r\n\r\n".formatted(request).getBytes(US_ASCII));
            assertTrue(new String(client.getInputStream().readAllBytes(), US_ASCII).startsWith("HTTP/1.1 403"));
        }
    }

    private static GitRemote remote(int port) {
        return new GitRemote(
                URI.create("https://example.org:%d/repo".formatted(port)), new InetSocketAddress(LOOPBACK, port));
    }
}
