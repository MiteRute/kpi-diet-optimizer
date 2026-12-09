package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemRequest;
import com.dietoptimizer.dto.pantry.PantryUpdateRequest;
import com.dietoptimizer.model.PantryItem;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.User;
import com.dietoptimizer.repository.PantryItemRepository;
import com.dietoptimizer.repository.PantryMovementRepository;
import com.dietoptimizer.repository.ProductRepository;
import com.dietoptimizer.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PantryServiceLimitTest {

    private PantryItemRepository pantry;
    private ProductRepository products;
    private PantryService service;
    private final User user = User.builder().id(1L).email("t@kpi.ua").passwordHash("h").build();
    private final Product broccoli = Product.builder().id(21L).name("Броколі").build();
    private final Product rice = Product.builder().id(15L).name("Рис").build();

    @BeforeEach
    void setUp() {
        pantry = mock(PantryItemRepository.class);
        products = mock(ProductRepository.class);
        UserRepository users = mock(UserRepository.class);
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(products.findAllById(any())).thenReturn(List.of(broccoli, rice));
        // Давній запис понад межу (введений до появи обмеження)
        when(pantry.findByUserIdOrderByProductNameAsc(1L)).thenReturn(List.of(
                PantryItem.builder().id(1L).user(user).product(broccoli).quantityG(59_889)
                        .addedAt(LocalDateTime.now()).build()));
        service = new PantryService(pantry, products, users, mock(PantryMovementRepository.class));
    }

    @Test
    @DisplayName("A new or changed pantry quantity over 10 000 g is refused with 400 and a clear message")
    void quantityOverLimitIsRefused() {
        assertThatThrownBy(() -> service.updatePantry(1L, new PantryUpdateRequest(List.of(
                new PantryItemRequest(21L, 59_889), new PantryItemRequest(15L, 10_001)))))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getReason()).isEqualTo("Запас одного продукту не може перевищувати 10 000 г (мл)");
                });
        assertThatThrownBy(() -> service.updatePantry(1L, new PantryUpdateRequest(List.of(
                new PantryItemRequest(21L, 60_000)))))
                .isInstanceOf(ResponseStatusException.class);
        verify(pantry, never()).saveAll(any());
    }

    @Test
    @DisplayName("Exactly 10 000 g is accepted, and an unchanged older value over the limit does not block the save")
    void limitIsInclusiveAndLegacyValueStays() {
        service.updatePantry(1L, new PantryUpdateRequest(List.of(
                new PantryItemRequest(21L, 59_889), new PantryItemRequest(15L, 10_000))));
        verify(pantry).saveAll(any());
    }
}
