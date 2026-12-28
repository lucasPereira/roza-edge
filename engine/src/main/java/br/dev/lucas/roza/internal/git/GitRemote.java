package br.dev.lucas.roza.internal.git;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

record GitRemote(URI uri, InetSocketAddress address) {
    private static final Pattern SSH_SUBMODULE =
            Pattern.compile("(?:git@([a-zA-Z0-9.-]+):|ssh://git@([a-zA-Z0-9.-]+)(?::22)?/)(.+)");

    private static final List<String> SSH_HOSTS = List.of("github.com", "gitlab.com", "bitbucket.org");

    static URI submoduleUri(String address) {
        Matcher matcher = SSH_SUBMODULE.matcher(address);
        if (matcher.matches()) {
            String host = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (SSH_HOSTS.contains(host)) {
                return URI.create("https://%s/%s".formatted(host, matcher.group(3)));
            }
            throw new IllegalArgumentException("The submodule has no known public HTTPS equivalent.");
        }
        try {
            return URI.create(address);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid submodule URL.");
        }
    }

    static GitRemote resolve(URI repository) {
        String host = repository.getHost();
        if (!"https".equalsIgnoreCase(repository.getScheme())
                || host == null
                || host.contains("%")
                || repository.getRawUserInfo() != null
                || repository.getRawQuery() != null
                || repository.getRawFragment() != null
                || repository.getPort() == 0
                || repository.getPort() > 65535
                || repository.getRawAuthority().endsWith(":")) {
            throw new IllegalArgumentException(
                    "Use an anonymous HTTPS repository URL without credentials, query or fragment.");
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            for (InetAddress address : addresses) {
                if (!isPublic(address)) {
                    throw new IllegalArgumentException("Git repositories must be publicly reachable.");
                }
            }
            // Reject noncanonical numeric hosts that Java and libcurl can interpret differently.
            if (host.matches("(?i)(?:0x[0-9a-f]+|[0-9]+)(?:[.](?:0x[0-9a-f]+|[0-9]+))*[.]?")
                    && !host.equals(addresses[0].getHostAddress())) {
                throw new IllegalArgumentException("Use a canonical public Git hostname.");
            }
            int port = repository.getPort() == -1 ? 443 : repository.getPort();
            return new GitRemote(repository, new InetSocketAddress(addresses[0], port));
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("Could not resolve the Git host.");
        }
    }

    private static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        int first = Byte.toUnsignedInt(bytes[0]);
        int second = Byte.toUnsignedInt(bytes[1]);
        int third = Byte.toUnsignedInt(bytes[2]);
        if (address instanceof Inet6Address) {
            // IPv6 global unicast, excluding special-purpose, documentation and 6to4 prefixes.
            return first >= 0x20
                    && first <= 0x3f
                    && !(first == 0x20 && second == 0x01 && third < 2)
                    && !(first == 0x20 && second == 0x01 && third == 0x0d && bytes[3] == (byte) 0xb8)
                    && !(first == 0x20 && second == 0x02)
                    && !(first == 0x3f && second == 0xff && third < 0x10);
        }
        return !address.isSiteLocalAddress()
                && !address.isLoopbackAddress()
                && !address.isLinkLocalAddress()
                && first != 0
                && first < 224
                && !(first == 100 && second >= 64 && second <= 127)
                && !(first == 192 && second == 0 && (third == 0 || third == 2))
                && !(first == 192 && second == 88 && third == 99)
                && !(first == 198 && (second == 18 || second == 19))
                && !(first == 198 && second == 51 && third == 100)
                && !(first == 203 && second == 0 && third == 113);
    }
}
