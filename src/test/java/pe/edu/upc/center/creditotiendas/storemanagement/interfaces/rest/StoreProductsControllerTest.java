package pe.edu.upc.center.creditotiendas.storemanagement.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.shared.interfaces.rest.GlobalExceptionHandler;
import pe.edu.upc.center.creditotiendas.storemanagement.application.commandservices.ProductCommandService;
import pe.edu.upc.center.creditotiendas.storemanagement.application.queryservices.ProductQueryService;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Product;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateProductCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.queries.GetActiveProductsByStoreIdQuery;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.queries.GetAllProductsByStoreIdQuery;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.queries.GetProductByIdQuery;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.ProductTypes;
import pe.edu.upc.center.creditotiendas.storemanagement.infrastructure.security.StoreAuthorization;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice test of {@link StoreProductsController}. Covers the three {@code storeAuthorization}
 * gates (canManageStore, canViewCatalog) and the branching of the GET response between the
 * store admin view (all products) and the client view (active products only).
 */
@WebMvcTest(controllers = StoreProductsController.class)
@Import({StoreProductsControllerTest.MethodSecurityConfig.class, GlobalExceptionHandler.class})
class StoreProductsControllerTest {

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ProductCommandService productCommandService;
    @MockitoBean private ProductQueryService productQueryService;
    @MockitoBean(name = "storeAuthorization") private StoreAuthorization storeAuthorization;

    private static final String CREATE_PRODUCT_BODY = """
            {
              "name": "Arroz Costeño 5 kg",
              "description": "Arroz extra graneado",
              "type": "PRODUCT",
              "supplier": "Distribuidora",
              "brand": "Costeño",
              "cashPrice": 24.50,
              "creditPrice": 26.00
            }
            """;

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminOfTheStoreCreatesProduct() throws Exception {
        given(storeAuthorization.canManageStore(any(), eq(10L))).willReturn(true);
        given(productCommandService.handle(any(CreateProductCommand.class))).willReturn(Result.success(7L));
        given(productQueryService.handle(any(GetProductByIdQuery.class))).willReturn(Optional.of(sampleProduct(7L, 10L, true)));

        mockMvc.perform(post("/api/v1/stores/10/products")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PRODUCT_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(7));
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminOfAnotherStoreCannotCreateProduct() throws Exception {
        given(storeAuthorization.canManageStore(any(), eq(10L))).willReturn(false);

        mockMvc.perform(post("/api/v1/stores/10/products")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_PRODUCT_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STORE_ADMIN")
    void storeAdminViewReturnsAllProducts() throws Exception {
        given(storeAuthorization.canViewCatalog(any(), eq(10L))).willReturn(true);
        given(productQueryService.handle(any(GetAllProductsByStoreIdQuery.class))).willReturn(List.of(
                sampleProduct(1L, 10L, true),
                sampleProduct(2L, 10L, false)));

        mockMvc.perform(get("/api/v1/stores/10/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void clientWithActiveProfileSeesOnlyActiveProducts() throws Exception {
        given(storeAuthorization.canViewCatalog(any(), eq(10L))).willReturn(true);
        given(productQueryService.handle(any(GetActiveProductsByStoreIdQuery.class))).willReturn(List.of(
                sampleProduct(1L, 10L, true)));

        mockMvc.perform(get("/api/v1/stores/10/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].active").value(true));
    }

    @Test
    @WithMockUser(roles = "CLIENT")
    void clientWithoutActiveProfileCannotSeeCatalog() throws Exception {
        given(storeAuthorization.canViewCatalog(any(), eq(10L))).willReturn(false);

        mockMvc.perform(get("/api/v1/stores/10/products"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void anonymousCannotSeeCatalog() throws Exception {
        mockMvc.perform(get("/api/v1/stores/10/products"))
                .andExpect(status().isUnauthorized());
    }

    private static Product sampleProduct(Long id, Long storeId, boolean active) {
        var product = new Product(new CreateProductCommand(storeId, "Arroz Costeño 5 kg",
                "Arroz extra graneado", ProductTypes.PRODUCT, "Distribuidora", "Costeño", null,
                new BigDecimal("24.50"), new BigDecimal("26.00")));
        product.setId(id);
        if (!active) product.deactivate();
        return product;
    }
}
