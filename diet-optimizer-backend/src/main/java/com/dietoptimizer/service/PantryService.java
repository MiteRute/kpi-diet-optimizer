package com.dietoptimizer.service;

import com.dietoptimizer.dto.pantry.PantryItemRequest;
import com.dietoptimizer.dto.pantry.PantryItemResponse;
import com.dietoptimizer.dto.pantry.PantryUpdateRequest;
import com.dietoptimizer.model.PantryItem;
import com.dietoptimizer.model.Product;
import com.dietoptimizer.model.User;
import com.dietoptimizer.repository.PantryItemRepository;
import com.dietoptimizer.repository.ProductRepository;
import com.dietoptimizer.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PantryService {

    private final PantryItemRepository pantryItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<PantryItemResponse> getPantry(Long userId) {
        return pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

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

        pantryItemRepository.deleteByUserId(userId);
        pantryItemRepository.flush();

        List<PantryItem> newItems = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : quantityByProductId.entrySet()) {
            newItems.add(PantryItem.builder()
                    .user(user)
                    .product(productsById.get(entry.getKey()))
                    .quantityG(entry.getValue())
                    .build());
        }
        pantryItemRepository.saveAll(newItems);

        return pantryItemRepository.findByUserIdOrderByProductNameAsc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public void clearPantry(Long userId) {
        pantryItemRepository.deleteByUserId(userId);
    }

    private PantryItemResponse toResponse(PantryItem item) {
        Product p = item.getProduct();
        return new PantryItemResponse(
                item.getId(),
                p.getId(),
                p.getName(),
                p.getPackageSizeG(),
                item.getQuantityG()
        );
    }
}
