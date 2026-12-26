package com.bankofmars.wire.envelope;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CanonicalJsonTest {

    @Test
    void mapKeyOrderIsDeterministicAcrossInsertionOrders() {
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("z", 1);
        first.put("a", "alpha");
        Map<String, Object> nestedFirst = new LinkedHashMap<>();
        nestedFirst.put("d", true);
        nestedFirst.put("b", List.of(3, 2, 1));
        first.put("m", nestedFirst);

        Map<String, Object> second = new LinkedHashMap<>();
        Map<String, Object> nestedSecond = new LinkedHashMap<>();
        nestedSecond.put("b", List.of(3, 2, 1));
        nestedSecond.put("d", true);
        second.put("m", nestedSecond);
        second.put("a", "alpha");
        second.put("z", 1);

        String json1 = CanonicalJson.toCanonicalJson(first);
        String json2 = CanonicalJson.toCanonicalJson(second);

        assertThat(json1).isEqualTo("{\"a\":\"alpha\",\"m\":{\"b\":[3,2,1],\"d\":true},\"z\":1}");
        assertThat(json2).isEqualTo(json1);
        assertThat(CanonicalJson.toCanonicalBytes(first))
                .isEqualTo(json1.getBytes(StandardCharsets.UTF_8))
                .isEqualTo(CanonicalJson.toCanonicalBytes(second));
    }

    @Test
    void canonicalizeJsonSortsNestedKeysAndStripsWhitespace() {
        String prettyUnordered = """
                {
                  "zeta" : [ { "b": 2, "a": 1 }, "火星" ],
                  "alpha": null,
                  "beta" : "é"
                }
                """;

        assertThat(CanonicalJson.canonicalizeJson(prettyUnordered))
                .isEqualTo("{\"alpha\":null,\"beta\":\"é\",\"zeta\":[{\"a\":1,\"b\":2},\"火星\"]}");
    }

    @Test
    void canonicalizeJsonRejectsTrailingTokensAndBlankInput() {
        assertThatThrownBy(() -> CanonicalJson.canonicalizeJson("{\"a\":1} {\"b\":2}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CanonicalJson.canonicalizeJson("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void instantSerializesAsIso8601UtcString() {
        Map<String, Object> payload = Map.of("ts", Instant.parse("2026-12-24T17:15:00Z"));
        assertThat(CanonicalJson.toCanonicalJson(payload))
                .isEqualTo("{\"ts\":\"2026-12-24T17:15:00Z\"}");
    }

    @Test
    void sha256HexMatchesStandardVectorsInLowercase() {
        assertThat(CanonicalJson.sha256Hex(""))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
                .hasSize(64);
        assertThat(CanonicalJson.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(CanonicalJson.sha256Hex("abc".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo(CanonicalJson.sha256Hex("abc"));
    }
}
