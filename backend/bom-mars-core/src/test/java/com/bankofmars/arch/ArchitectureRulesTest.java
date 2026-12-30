package com.bankofmars.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Set;

/**
 * Compile/bytecode-level enforcement of ADR-002 module boundaries and ADR-007 Clock injection.
 */
@AnalyzeClasses(packages = "com.bankofmars", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureRulesTest {

    @ArchTest
    static final ArchRule noCyclesBetweenTopLevelModules =
            slices().matching("com.bankofmars.(*)..")
                    .should().beFreeOfCycles()
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noDirectSystemClockCallsOutsideClockAdapter =
            noClasses()
                    .that().resideOutsideOfPackages("com.bankofmars.shared.time..", "com.bankofmars.config..")
                    .should().callMethod(Instant.class, "now")
                    .orShould().callMethod(LocalDate.class, "now")
                    .orShould().callMethod(LocalDateTime.class, "now")
                    .orShould().callMethod(OffsetDateTime.class, "now")
                    .orShould().callMethod(ZonedDateTime.class, "now")
                    .orShould().callMethod(Clock.class, "systemUTC")
                    .orShould().callMethod(Clock.class, "systemDefaultZone")
                    .orShould().callMethod(System.class, "currentTimeMillis")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule sharedDependsOnNothingInternal =
            noClasses()
                    .that().resideInAPackage("com.bankofmars.shared..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.bankofmars.time..",
                            "com.bankofmars.auth..",
                            "com.bankofmars.ledger..",
                            "com.bankofmars.transfer..",
                            "com.bankofmars.settlement..",
                            "com.bankofmars.compliance..",
                            "com.bankofmars.recon..",
                            "com.bankofmars.outbox..",
                            "com.bankofmars.audit..",
                            "com.bankofmars.status..",
                            "com.bankofmars.analytics..",
                            "com.bankofmars.observability..")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule timeDependsOnNothingInternal =
            noClasses()
                    .that().resideInAPackage("com.bankofmars.time..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.bankofmars.shared..",
                            "com.bankofmars.auth..",
                            "com.bankofmars.ledger..",
                            "com.bankofmars.transfer..",
                            "com.bankofmars.settlement..",
                            "com.bankofmars.compliance..",
                            "com.bankofmars.recon..",
                            "com.bankofmars.outbox..",
                            "com.bankofmars.audit..",
                            "com.bankofmars.status..",
                            "com.bankofmars.analytics..",
                            "com.bankofmars.observability..")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule transferNeverDependsOnSettlementWorkerInternals =
            noClasses()
                    .that().resideInAPackage("com.bankofmars.transfer..")
                    .should().dependOnClassesThat().resideInAPackage("com.bankofmars.settlement.worker..")
                    .allowEmptyShould(true);

    @ArchTest
    static final ArchRule statusIsStrictlyReadOnly =
            noClasses()
                    .that().resideInAPackage("com.bankofmars.status..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "com.bankofmars.transfer.internal..",
                            "com.bankofmars.transfer.interplanetary..",
                            "com.bankofmars.transfer.lifecycle..",
                            "com.bankofmars.settlement.worker..",
                            "com.bankofmars.ledger.posting..")
                    .allowEmptyShould(true);

    private static final Set<String> ALLOWED_NON_MONEY_FLOATING_POINT_FIELDS = Set.of(
            // Astronomical Mars Sol Date (fractional sol timestamps), never currency:
            "com.bankofmars.transfer.internal.TransferService$StructuredEtaDto.marsMsd",
            "com.bankofmars.transfer.internal.TransferService$JourneyEventDto.observedAtMsd",
            // SLA percentage and latency percentiles (milliseconds), never currency:
            "com.bankofmars.analytics.AnalyticsService$OverviewKpis.slaAttainmentPct",
            "com.bankofmars.analytics.AnalyticsService$OverviewKpis.settlementP50Ms",
            "com.bankofmars.analytics.AnalyticsService$OverviewKpis.settlementP95Ms",
            "com.bankofmars.analytics.AnalyticsService$OverviewKpis.settlementP99Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencyStats.avgMs",
            "com.bankofmars.analytics.AnalyticsService$LatencyStats.p50Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencyStats.p95Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencyStats.p99Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencySeriesPoint.p50Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencySeriesPoint.p95Ms",
            "com.bankofmars.analytics.AnalyticsService$LatencySeriesPoint.avgLightTimeMs"
    );

    private static final DescribedPredicate<JavaField> NOT_ALLOWED_NON_MONEY_FIELD =
            DescribedPredicate.not(new DescribedPredicate<>("an explicitly allowlisted non-money MSD/metric field") {
                @Override
                public boolean test(JavaField field) {
                    return ALLOWED_NON_MONEY_FLOATING_POINT_FIELDS.contains(
                            field.getOwner().getName() + "." + field.getName());
                }
            });

    @ArchTest
    static final ArchRule noFloatingPointFieldsInLedgerOrMoneyDomain =
            noFields()
                    .that().areDeclaredInClassesThat().resideInAnyPackage(
                            "com.bankofmars.ledger..",
                            "com.bankofmars.shared.domain..",
                            "com.bankofmars.transfer..",
                            "com.bankofmars.settlement..",
                            "com.bankofmars.recon..",
                            "com.bankofmars.analytics..")
                    .and(NOT_ALLOWED_NON_MONEY_FIELD)
                    .should().haveRawType(float.class)
                    .orShould().haveRawType(double.class)
                    .orShould().haveRawType(Float.class)
                    .orShould().haveRawType(Double.class)
                    .allowEmptyShould(true);
}
