package pe.edu.upc.center.creditotiendas.storemanagement.application.internal.commandservices;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pe.edu.upc.center.creditotiendas.shared.application.result.ApplicationError;
import pe.edu.upc.center.creditotiendas.shared.application.result.Result;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.aggregates.Store;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.CreateStoreCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.commands.UpdateStoreStatusCommand;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.model.valueobjects.Ruc;
import pe.edu.upc.center.creditotiendas.storemanagement.domain.repositories.StoreRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link StoreCommandServiceImpl}. Covers the three relevant branches of US-13:
 * conflict on duplicate RUC, the happy-path creation, and the not-found path of a status change.
 */
@ExtendWith(MockitoExtension.class)
class StoreCommandServiceImplTest {

    @Mock private StoreRepository storeRepository;
    @InjectMocks private StoreCommandServiceImpl service;

    @Test
    void createStoreFailsWhenRucAlreadyExists() {
        when(storeRepository.existsByRuc(new Ruc("20601234567"))).thenReturn(true);

        var result = service.handle(validCreateCommand());

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("STORE_CONFLICT");
        verify(storeRepository, never()).save(any());
    }

    @Test
    void createStorePersistsAndReturnsTheNewId() {
        when(storeRepository.existsByRuc(any(Ruc.class))).thenReturn(false);
        given(storeRepository.save(any(Store.class))).willAnswer(invocation -> {
            Store s = invocation.getArgument(0);
            s.setId(55L);
            return s;
        });

        var result = service.handle(validCreateCommand());

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result)).isEqualTo(55L);
    }

    @Test
    void updateStatusReturnsNotFoundWhenStoreDoesNotExist() {
        when(storeRepository.findById(99L)).thenReturn(Optional.empty());

        var result = service.handle(new UpdateStoreStatusCommand(99L, false));

        assertThat(result.isFailure()).isTrue();
        assertThat(errorOf(result).code()).isEqualTo("STORE_NOT_FOUND");
    }

    @Test
    void updateStatusDeactivatesTheStore() {
        var store = new Store(validCreateCommand());
        store.setId(1L);
        when(storeRepository.findById(1L)).thenReturn(Optional.of(store));
        given(storeRepository.save(any(Store.class))).willAnswer(i -> i.getArgument(0));

        var result = service.handle(new UpdateStoreStatusCommand(1L, false));

        assertThat(result.isSuccess()).isTrue();
        assertThat(valueOf(result).isActive()).isFalse();
    }

    private static CreateStoreCommand validCreateCommand() {
        return new CreateStoreCommand("20601234567", "Bodega Don Lucho S.A.C.",
                "Bodega Don Lucho", "Av. Los Olivos 123", "987654321");
    }

    private static <T> ApplicationError errorOf(Result<T, ApplicationError> result) {
        return ((Result.Failure<T, ApplicationError>) result).error();
    }

    private static <T> T valueOf(Result<T, ApplicationError> result) {
        return ((Result.Success<T, ApplicationError>) result).value();
    }
}
