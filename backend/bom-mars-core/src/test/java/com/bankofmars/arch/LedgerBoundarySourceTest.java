package com.bankofmars.arch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces ADR-002 SQL ownership rule: only {@code com.bankofmars.ledger} may issue
 * {@code INSERT INTO ledger_entries} or {@code UPDATE accounts SET balance_minor}.
 */
class LedgerBoundarySourceTest {

    private static final Pattern FORBIDDEN_LEDGER_WRITE = Pattern.compile(
            "(?is)(insert\\s+into\\s+ledger_entries|update\\s+accounts\\s+set\\s+[^;]*balance_minor)");

    @Test
    void onlyLedgerModuleWritesLedgerEntriesOrAccountBalances() throws IOException {
        Path root = Path.of("src/main/java/com/bankofmars");
        if (!Files.isDirectory(root)) {
            return;
        }
        List<String> violations = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().replace('\\', '/').contains("/com/bankofmars/ledger/"))
                    .forEach(p -> {
                        try {
                            String content = Files.readString(p);
                            if (FORBIDDEN_LEDGER_WRITE.matcher(content).find()) {
                                violations.add(p.toString());
                            }
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    });
        }
        assertThat(violations)
                .as("Only com.bankofmars.ledger may write ledger_entries or accounts.balance_minor")
                .isEmpty();
    }
}
