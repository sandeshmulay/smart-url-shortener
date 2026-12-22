package com.linksnap.linksnap.analytics;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Writes small, real MaxMind DB files ({@code .mmdb}) for tests, following the published
 * MaxMind DB format 2.0 (IPv4 tree, 24-bit records). They hold only what the country lookup
 * reads, {@code country.iso_code}, so tests exercise the real GeoIP2 reader without
 * committing a licensed GeoLite2 database.
 *
 * <p>Files go to {@code target/test-geoip/} with unique names, never a JUnit temporary
 * directory: the reader memory-maps the file, and Windows cannot delete a mapped file
 * until the JVM exits. {@code mvn clean} removes them.
 */
public final class TestGeoDatabase {

    private static final Path DIRECTORY = Path.of("target", "test-geoip");

    private static final int RECORD_SIZE_BITS = 24;

    private static final int TYPE_STRING = 2;
    private static final int TYPE_UINT16 = 5;
    private static final int TYPE_UINT32 = 6;
    private static final int TYPE_MAP = 7;
    private static final int TYPE_UINT64 = 9;
    private static final int TYPE_ARRAY = 11;

    private static final byte[] METADATA_MARKER = concat(
            new byte[] {(byte) 0xAB, (byte) 0xCD, (byte) 0xEF}, "MaxMind.com".getBytes(StandardCharsets.US_ASCII));

    private TestGeoDatabase() {
    }

    /**
     * Writes a database of the given type mapping IPv4 networks to country codes.
     *
     * @param databaseType for example {@code GeoLite2-Country} or {@code GeoLite2-City}
     * @param countries    CIDR network (such as {@code 81.2.69.0/24}) to ISO country code;
     *                     networks must not overlap
     */
    public static Path write(String databaseType, Map<String, String> countries) {
        Node root = new Node();
        Map<String, Integer> dataOffsets = new LinkedHashMap<>();
        ByteArrayOutputStream data = new ByteArrayOutputStream();

        for (Map.Entry<String, String> network : countries.entrySet()) {
            Integer offset = dataOffsets.get(network.getValue());
            if (offset == null) {
                offset = data.size();
                dataOffsets.put(network.getValue(), offset);
                data.writeBytes(countryRecord(network.getValue()));
            }
            insert(root, network.getKey(), offset);
        }

        List<Node> nodes = new ArrayList<>();
        number(root, nodes);
        int nodeCount = nodes.size();

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        for (Node node : nodes) {
            writeRecord(file, recordValue(node.left, nodeCount));
            writeRecord(file, recordValue(node.right, nodeCount));
        }
        file.writeBytes(new byte[16]); // data section separator
        file.writeBytes(data.toByteArray());
        file.writeBytes(METADATA_MARKER);
        file.writeBytes(metadata(nodeCount, databaseType));

        try {
            Files.createDirectories(DIRECTORY);
            Path path = DIRECTORY.resolve(databaseType + "-" + UUID.randomUUID() + ".mmdb");
            Files.write(path, file.toByteArray());
            return path;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** A file that exists but is not a MaxMind database. */
    public static Path writeGarbage() {
        try {
            Files.createDirectories(DIRECTORY);
            Path path = DIRECTORY.resolve("garbage-" + UUID.randomUUID() + ".mmdb");
            Files.writeString(path, "this is not a MaxMind database");
            return path;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    // --- search tree ---

    /** A tree node; each side is another node, a data offset (Integer), or null for "no data". */
    private static final class Node {
        Object left;
        Object right;
        int number;
    }

    private static void insert(Node root, String cidr, int dataOffset) {
        String[] parts = cidr.split("/");
        byte[] address;
        try {
            address = InetAddress.getByName(parts[0]).getAddress();
        } catch (IOException exception) {
            throw new IllegalArgumentException(cidr, exception);
        }
        int prefixLength = Integer.parseInt(parts[1]);
        if (address.length != 4 || prefixLength < 1 || prefixLength > 32) {
            throw new IllegalArgumentException("IPv4 networks of /1 to /32 only: " + cidr);
        }

        Node node = root;
        for (int bit = 0; bit < prefixLength; bit++) {
            boolean right = ((address[bit / 8] >> (7 - bit % 8)) & 1) == 1;
            if (bit == prefixLength - 1) {
                if (right) {
                    node.right = dataOffset;
                } else {
                    node.left = dataOffset;
                }
                return;
            }
            Object next = right ? node.right : node.left;
            if (!(next instanceof Node)) {
                if (next != null) {
                    throw new IllegalArgumentException("Overlapping network: " + cidr);
                }
                next = new Node();
                if (right) {
                    node.right = next;
                } else {
                    node.left = next;
                }
            }
            node = (Node) next;
        }
    }

    private static void number(Node node, List<Node> nodes) {
        node.number = nodes.size();
        nodes.add(node);
        if (node.left instanceof Node left) {
            number(left, nodes);
        }
        if (node.right instanceof Node right) {
            number(right, nodes);
        }
    }

    /** Spec: a node number, node_count for "no data", or node_count + 16 + data offset. */
    private static int recordValue(Object side, int nodeCount) {
        if (side instanceof Node node) {
            return node.number;
        }
        if (side instanceof Integer dataOffset) {
            return nodeCount + 16 + dataOffset;
        }
        return nodeCount;
    }

    private static void writeRecord(ByteArrayOutputStream out, int value) {
        if (value >= 1 << RECORD_SIZE_BITS) {
            throw new IllegalStateException("record too large");
        }
        out.write(value >> 16);
        out.write(value >> 8);
        out.write(value);
    }

    // --- data section encoding ---

    private static byte[] countryRecord(String isoCode) {
        Map<String, Object> country = new LinkedHashMap<>();
        country.put("iso_code", isoCode);
        country.put("names", Map.of("en", isoCode));
        return encode(Map.of("country", country));
    }

    private static byte[] metadata(int nodeCount, String databaseType) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("node_count", new Uint(TYPE_UINT32, nodeCount));
        metadata.put("record_size", new Uint(TYPE_UINT16, RECORD_SIZE_BITS));
        metadata.put("ip_version", new Uint(TYPE_UINT16, 4));
        metadata.put("database_type", databaseType);
        metadata.put("languages", List.of("en"));
        metadata.put("binary_format_major_version", new Uint(TYPE_UINT16, 2));
        metadata.put("binary_format_minor_version", new Uint(TYPE_UINT16, 0));
        metadata.put("build_epoch", new Uint(TYPE_UINT64, 1_767_225_600L));
        metadata.put("description", Map.of("en", "LinkSnap test database"));
        return encode(metadata);
    }

    private record Uint(int type, long value) {
    }

    private static byte[] encode(Object value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (value instanceof String text) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            control(out, TYPE_STRING, bytes.length);
            out.writeBytes(bytes);
        } else if (value instanceof Uint uint) {
            byte[] bytes = BigInteger.valueOf(uint.value()).toByteArray();
            int start = bytes[0] == 0 ? 1 : 0; // drop the sign byte
            control(out, uint.type(), bytes.length - start);
            out.write(bytes, start, bytes.length - start);
        } else if (value instanceof Map<?, ?> map) {
            control(out, TYPE_MAP, map.size());
            map.forEach((key, entry) -> {
                out.writeBytes(encode(key));
                out.writeBytes(encode(entry));
            });
        } else if (value instanceof List<?> list) {
            control(out, TYPE_ARRAY, list.size());
            list.forEach(element -> out.writeBytes(encode(element)));
        } else {
            throw new IllegalArgumentException("Cannot encode " + value);
        }
        return out.toByteArray();
    }

    /** Control byte: type in the top 3 bits (0 = extended, in the next byte), size below. */
    private static void control(ByteArrayOutputStream out, int type, int size) {
        if (size >= 29) {
            throw new IllegalArgumentException("only sizes below 29 are needed here");
        }
        if (type <= 7) {
            out.write((type << 5) | size);
        } else {
            out.write(size);
            out.write(type - 7);
        }
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] result = new byte[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }
}
