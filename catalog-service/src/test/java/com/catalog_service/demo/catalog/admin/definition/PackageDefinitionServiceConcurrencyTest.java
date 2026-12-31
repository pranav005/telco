package com.catalog_service.demo.catalog.admin.definition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import com.catalog_service.demo.catalog.admin.AdminApiException;
import com.catalog_service.demo.catalog.admin.PriceVersionWriter;
import com.catalog_service.demo.catalog.repository.BundleProductRepository;
import com.catalog_service.demo.catalog.repository.CatalogBundleRepository;
import com.catalog_service.demo.catalog.repository.CatalogPackageRepository;
import com.catalog_service.demo.catalog.repository.CatalogProductRepository;
import com.catalog_service.demo.catalog.repository.ImportRunPackageRepository;
import com.catalog_service.demo.catalog.repository.ImportRunRepository;
import com.catalog_service.demo.catalog.repository.PackageBundleRepository;
import com.catalog_service.demo.catalog.repository.ProductAttributeRepository;
import com.catalog_service.demo.catalog.repository.ProductPriceRepository;

/**
 * Section 15, step 2: a deadlock ({@code 40P01}) or serialization failure ({@code 40001}) while
 * applying a definition is a 409 {@code CONCURRENT_CHANGE} asking to retry, never a 500, whether
 * it is raised inside the transaction or when it commits. Postgres reports both as SQLSTATEs on
 * the {@link SQLException} behind Spring's exception; other database errors are not conflicts and
 * propagate unchanged. The repositories are mocks, so a test can also check that nothing was
 * written before the failure.
 */
class PackageDefinitionServiceConcurrencyTest {

    private static final PackageDefinition DEFINITION =
            new PackageDefinition(1, "PKG_X", "X", List.of(), List.of());

    private final CatalogPackageRepository packages = mock(CatalogPackageRepository.class);
    private final CatalogProductRepository products = mock(CatalogProductRepository.class);
    private final ProductAttributeRepository attributes = mock(ProductAttributeRepository.class);
    private final ProductPriceRepository prices = mock(ProductPriceRepository.class);
    private final CatalogBundleRepository bundles = mock(CatalogBundleRepository.class);
    private final PackageBundleRepository packageBundles = mock(PackageBundleRepository.class);
    private final BundleProductRepository bundleProducts = mock(BundleProductRepository.class);
    private final ImportRunRepository importRuns = mock(ImportRunRepository.class);
    private final ImportRunPackageRepository importRunPackages = mock(ImportRunPackageRepository.class);
    private final PriceVersionWriter priceWriter = mock(PriceVersionWriter.class);

    /** A transaction that runs its callback, as a real one does before it commits. */
    private static final TransactionOperations RUNS_CALLBACK = new TransactionOperations() {
        @Override
        public <T> T execute(TransactionCallback<T> action) {
            return action.doInTransaction(null);
        }
    };

    @ParameterizedTest(name = "SQLSTATE {0}")
    @ValueSource(strings = { "40P01", "40001" })
    void deadlockOrSerializationFailureInsideTheTransactionIs409ConcurrentChangeAndNothingIsWritten(String state) {
        DataAccessException failure = failure(state);
        when(packages.findForUpdateByPackageId("PKG_X")).thenThrow(failure);

        assertConcurrentChange(service(RUNS_CALLBACK));

        verify(packages, never()).saveAndFlush(any());
        verifyNoInteractions(products, attributes, prices, bundles, packageBundles, bundleProducts, importRuns,
                importRunPackages, priceWriter);
    }

    @ParameterizedTest(name = "SQLSTATE {0}")
    @ValueSource(strings = { "40P01", "40001" })
    void deadlockOrSerializationFailureAtCommitIs409ConcurrentChange(String state) {
        DataAccessException failure = failure(state);
        TransactionOperations failsAtCommit = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                throw failure;
            }
        };

        assertConcurrentChange(service(failsAtCommit));
    }

    @ParameterizedTest(name = "SQLSTATE {0}")
    @CsvSource({
            "42P01",   // undefined_table
            "23503",   // foreign_key_violation
            "57014",   // query_canceled
    })
    void anUnrelatedDatabaseErrorIsNotAConflictAndPropagates(String state) {
        DataAccessException failure = failure(state);
        when(packages.findForUpdateByPackageId("PKG_X")).thenThrow(failure);

        assertThatThrownBy(() -> service(RUNS_CALLBACK).apply(DEFINITION, false)).isSameAs(failure);
    }

    private static void assertConcurrentChange(PackageDefinitionService service) {
        assertThatThrownBy(() -> service.apply(DEFINITION, false))
                .isInstanceOfSatisfying(AdminApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.toApiError().violations()).singleElement().satisfies(violation -> {
                        assertThat(violation.rule()).isEqualTo("CONCURRENT_CHANGE");
                        assertThat(violation.message()).contains("retry");
                    });
                });
    }

    private static DataAccessException failure(String sqlState) {
        return new ConcurrencyFailureException("database failure",
                new SQLException("simulated failure with SQLSTATE " + sqlState, sqlState));
    }

    private PackageDefinitionService service(TransactionOperations transactions) {
        return new PackageDefinitionService(packages, products, attributes, prices, bundles, packageBundles,
                bundleProducts, importRuns, importRunPackages, priceWriter, transactions,
                Clock.fixed(Instant.parse("2026-11-01T00:00:00Z"), ZoneOffset.UTC));
    }
}
