package pe.edu.upc.center.creditotiendas.storemanagement.application.internal.commandservices;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.storemanagement.application.internal.outboundservices.FileStorageException;
import pe.edu.upc.center.creditotiendas.storemanagement.application.internal.outboundservices.FileStorageService;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Product;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateProductCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.UploadProductImageCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.ProductTypes;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.repositories.MeasurementUnitRepository;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.repositories.ProductRepository;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.repositories.StoreRepository;
import pe.edu.upc.center.creditotiendas.storemanagement.infrastructure.caching.CatalogCacheNames;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link ProductCommandServiceImpl}. Focuses on the branching rules of US-11:
 * store existence and activity, measurement-unit existence, Cloudinary upload failures, and
 * the catalog cache invalidation that happens on every mutating path.
 */
@ExtendWith(MockitoExtension.class)
class ProductCommandServiceImplTest {

    @Mock private ProductRepository productRepository;
    @Mock private StoreRepository storeRepository;
    @Mock private MeasurementUnitRepository measurementUnitRepository;
    @Mock private FileStorageService fileStorageService;
    @Mock private CacheManager cacheManager;
    @Mock private Cache cache;

    private ProductCommandServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ProductCommandServiceImpl(productRepository, storeRepository,
                measurementUnitRepository, fileStorageService, cacheManager);
    }

    @Test
    void createProductFailsWhenStoreDoesNotExist() {
        when(storeRepository.findById(10L)).thenReturn(Optional.empty());

        var result = service.handle(validCreateCommand(10L, null));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("STORE_NOT_FOUND");
        verify(productRepository, never()).save(any());
    }

    @Test
    void createProductFailsWhenStoreIsDeactivated() {
        var store = new Store(validStoreCommand());
        store.setId(10L);
        store.deactivate();
        when(storeRepository.findById(10L)).thenReturn(Optional.of(store));

        var result = service.handle(validCreateCommand(10L, null));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("BUSINESS_RULE_VIOLATION");
    }

    @Test
    void createProductFailsWhenMeasurementUnitIsMissing() {
        var store = activeStore(10L);
        when(storeRepository.findById(10L)).thenReturn(Optional.of(store));
        when(measurementUnitRepository.existsById(3L)).thenReturn(false);

        var result = service.handle(validCreateCommand(10L, 3L));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("MEASUREMENT_UNIT_NOT_FOUND");
    }

    @Test
    void createProductPersistsAndEvictsTheCatalogCache() {
        var store = activeStore(10L);
        when(storeRepository.findById(10L)).thenReturn(Optional.of(store));
        given(productRepository.save(any(Product.class))).willAnswer(invocation -> {
            Product p = invocation.getArgument(0);
            p.setId(7L);
            return p;
        });
        when(cacheManager.getCache(CatalogCacheNames.ACTIVE_PRODUCTS_BY_STORE)).thenReturn(cache);

        var result = service.handle(validCreateCommand(10L, null));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result)).isEqualTo(7L);
        verify(cache).evict(10L);
    }

    @Test
    void uploadImageFailsWhenProductDoesNotExist() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        var result = service.handle(new UploadProductImageCommand(99L, new byte[]{1, 2, 3}, "image/jpeg"));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("PRODUCT_NOT_FOUND");
    }

    @Test
    void uploadImageMapsFileStorageFailureToUnexpectedError() {
        var product = new Product(validCreateCommand(10L, null));
        product.setId(7L);
        when(productRepository.findById(7L)).thenReturn(Optional.of(product));
        when(fileStorageService.upload(any(), any(), any()))
                .thenThrow(new FileStorageException("Invalid image file"));

        var result = service.handle(new UploadProductImageCommand(7L, new byte[]{1}, "image/jpeg"));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("UNEXPECTED_ERROR");
        verify(productRepository, never()).save(any());
    }

    @Test
    void uploadImageUpdatesTheProductAndEvictsTheCacheOnSuccess() {
        var product = new Product(validCreateCommand(10L, null));
        product.setId(7L);
        when(productRepository.findById(7L)).thenReturn(Optional.of(product));
        when(fileStorageService.upload(any(), any(), any())).thenReturn("https://cdn.test/product-7.jpg");
        given(productRepository.save(any(Product.class))).willAnswer(i -> i.getArgument(0));
        when(cacheManager.getCache(CatalogCacheNames.ACTIVE_PRODUCTS_BY_STORE)).thenReturn(cache);

        var result = service.handle(new UploadProductImageCommand(7L, new byte[]{1}, "image/jpeg"));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).getImageUrl()).isEqualTo("https://cdn.test/product-7.jpg");
        verify(cache).evict(10L);
    }

    private static CreateProductCommand validCreateCommand(Long storeId, Long measurementUnitId) {
        return new CreateProductCommand(storeId, "Arroz Costeño 5 kg", "Arroz extra graneado",
                ProductTypes.PRODUCT, "Distribuidora", "Costeño", measurementUnitId,
                new BigDecimal("24.50"), new BigDecimal("26.00"));
    }

    private static CreateStoreCommand validStoreCommand() {
        return new CreateStoreCommand("20601234567", "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321");
    }

    private static Store activeStore(Long id) {
        var store = new Store(validStoreCommand());
        store.setId(id);
        return store;
    }

    private static <T> ApplicationError errorOf(Result<T, ApplicationError> result) {
        return ((Result.Failure<T, ApplicationError>) result).error();
    }

    private static <T> T valueOf(Result<T, ApplicationError> result) {
        return ((Result.Success<T, ApplicationError>) result).value();
    }
}
