package br.dev.lucas.roza.internal.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GitRemoteTest {
    @Test
    void acceptsPublicHttpsOriginsOnCustomPorts() {
        URI uri = URI.create("https://1.1.1.1:8443/project.git");
        GitRemote remote = GitRemote.resolve(uri);
        assertEquals(uri, remote.uri());
        assertEquals("1.1.1.1", remote.address().getAddress().getHostAddress());
        assertEquals(8443, remote.address().getPort());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "file:///repo",
                "http://1.1.1.1/project.git",
                "ssh://git@github.com/project.git",
                "https://user@1.1.1.1/project.git",
                "https://1.1.1.1:0/repo",
                "https://1.1.1.1/repo?auth=1",
                "https://1.1.1.1/repo#fragment",
                "https://127.0.0.1/",
                "https://192.168.1.1/",
                "https://169.254.169.254/",
                "https://100.64.0.1/",
                "https://10.1.2.3/",
                "https://172.16.0.1/",
                "https://0177.0.0.1/",
                "https://2130706433/",
                "https://[::1]/",
                "https://[::ffff:192.168.1.1]/",
                "https://[2001:db8::2]/",
                "https://[fc00::1]/"
            })
    void rejectsNonPublicOrAuthenticatedEndpoints(String address) {
        assertThrows(IllegalArgumentException.class, () -> GitRemote.resolve(URI.create(address)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"github.com", "gitlab.com", "bitbucket.org"})
    void resolvesRecognizedSshAddressesOnlyForSubmodules(String host) {
        URI expected = URI.create("https://%s/acme/engine.git".formatted(host));
        assertEquals(expected, GitRemote.submoduleUri("git@%s:acme/engine.git".formatted(host)));
        assertEquals(expected, GitRemote.submoduleUri("ssh://git@%s:22/acme/engine.git".formatted(host)));
        assertEquals(expected, GitRemote.submoduleUri(expected.toString()));
    }

    @Test
    void rejectsUnknownSshSubmoduleHosts() {
        assertThrows(IllegalArgumentException.class, () -> GitRemote.submoduleUri("git@example.org:group/repo"));
    }
}
