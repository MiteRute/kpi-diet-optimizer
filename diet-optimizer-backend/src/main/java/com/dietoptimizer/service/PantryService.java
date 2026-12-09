package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemRequest;
import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.pantry.PantryUpdateRequest;
import com.dietoptimizer.model.PantryItem;
import com.dietoptimizer.model.PantryMovement;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.User;
import com.dietoptimizer.repository.PantryItemRepository;
import com.dietoptimizer.repository.PantryMovementRepository;
import com.dietoptimizer.repository.ProductRepository;
import com.dietoptimizer.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PantryService {

    private final PantryItemRepository pantryItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final PantryMovementRepository movementRepository;

    @Transactional(readOnly = true)
    public List<PantryItemResponse> getPantry(Long userId) {
        return pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    /** Межа одного запису запасу, г (мл): захищає від помилкового вводу на кшталт 59 889 г. */
    public static final int MAX_PANTRY_QUANTITY_G = 10_000;
    static final String TOO_LARGE_MESSAGE = "Запас одного продукту не може перевищувати 10 000 г (мл)";

    @Transactional
    public List<PantryItemResponse> updatePantry(Long userId, PantryUpdateRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Користувача не знайдено"));

        // Deduplicate by productId (last value wins) and discard 0g items
        Map<Long, Integer> quantityByProductId = new LinkedHashMap<>();
        for (PantryItemRequest item : request.items()) {
            if (item.quantityG() > 0) {
                quantityByProductId.put(item.productId(), item.quantityG());
            } else {
                quantityByProductId.remove(item.productId());
            }
        }

        Map<Long, Product> productsById = productRepository.findAllById(quantityByProductId.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        for (Long productId : quantityByProductId.keySet()) {
            if (!productsById.containsKey(productId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Невідомий продукт: " + productId);
            }
        }

        // Оновлюємо записи на місці, щоб не втратити added_at (від нього рахується термін придатності);
        // кожна ручна зміна записується в журнал рухом MANUAL
        Map<Long, PantryItem> existingByProductId = new LinkedHashMap<>();
        for (PantryItem item : pantryItemRepository.findByUserIdOrderByProductNameAsc(userId)) {
            existingByProductId.put(item.getProduct().getId(), item);
        }
        // Межа 10 000 г діє на нові й змінені значення; давній більший запис без змін не блокує збереження решти
        for (Map.Entry<Long, Integer> entry : quantityByProductId.entrySet()) {
            PantryItem existing = existingByProductId.get(entry.getKey());
            boolean unchanged = existing != null && existing.getQuantityG().equals(entry.getValue());
            if (entry.getValue() > MAX_PANTRY_QUANTITY_G && !unchanged) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, TOO_LARGE_MESSAGE);
            }
        }
        List<PantryMovement> movements = new ArrayList<>();
        List<PantryItem> toDelete = new ArrayList<>();
        for (PantryItem existing : existingByProductId.values()) {
            if (!quantityByProductId.containsKey(existing.getProduct().getId())) {
                movements.add(manual(userId, existing.getProduct(), -existing.getQuantityG(), existing));
                toDelete.add(existing);
            }
        }
        List<PantryItem> toSave = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : quantityByProductId.entrySet()) {
            PantryItem existing = existingByProductId.get(entry.getKey());
            if (existing == null) {
                PantryItem created = PantryItem.builder()
                        .user(user)
                        .product(productsById.get(entry.getKey()))
                        .quantityG(entry.getValue())
                        .build();
                movements.add(manual(userId, created.getProduct(), entry.getValue(), null));
                toSave.add(created);
            } else if (!existing.getQuantityG().equals(entry.getValue())) {
                movements.add(manual(userId, existing.getProduct(), entry.getValue() - existing.getQuantityG(), existing));
                if (entry.getValue() > existing.getQuantityG()) {
                    // Користувач докупив продукт: термін придатності рахуємо від сьогодні
                    existing.setAddedAt(LocalDateTime.now());
                }
                existing.setQuantityG(entry.getValue());
                toSave.add(existing);
            }
        }
        pantryItemRepository.deleteAll(toDelete);
        pantryItemRepository.flush();
        pantryItemRepository.saveAll(toSave);
        movements.removeIf(m -> m.getDeltaG() == 0);
        movementRepository.saveAll(movements);

        return pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    /** Видаляє один запис запасів (наприклад, прострочений) і пише рух MANUAL у журнал. */
    @Transactional
    public List<PantryItemResponse> deleteItem(Long userId, Long productId) {
        PantryItem item = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .filter(pi -> pi.getProduct().getId().equals(productId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Запису в домашніх запасах не знайдено"));
        if (item.getQuantityG() > 0) {
            movementRepository.save(manual(userId, item.getProduct(), -item.getQuantityG(), item));
        }
        pantryItemRepository.delete(item);
        pantryItemRepository.flush();
        return getPantry(userId);
    }

    @Transactional
    public void clearPantry(Long userId) {
        List<PantryMovement> movements = pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .filter(item -> item.getQuantityG() > 0)
                .map(item -> manual(userId, item.getProduct(), -item.getQuantityG(), item))
                .toList();
        pantryItemRepository.deleteByUserId(userId);
        movementRepository.saveAll(movements);
    }

    private static PantryMovement manual(Long userId, Product product, int deltaG, PantryItem before) {
        return PantryMovement.builder()
                .userId(userId)
                .product(product)
                .deltaG(deltaG)
                .reason(PantryMovement.MANUAL)
                .addedAtBefore(before != null ? before.getAddedAt() : null)
                .build();
    }

    private PantryItemResponse toResponse(PantryItem item) {
        Product p = item.getProduct();
        return new PantryItemResponse(
                item.getId(),
                p.getId(),
                p.getName(),
                p.getPackageSizeG(),
                item.getQuantityG(),
                item.getAddedAt(),
                PantryShelfLife.expiresAt(p, item.getAddedAt()),
                PantryShelfLife.isExpired(item, LocalDateTime.now())
        );
    }
}
