package com.aieyaan.splynt.inventory;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Pageable;

public interface InventoryMovementRepository
        extends JpaRepository<InventoryMovement, Long> {

    List<InventoryMovement>
            findAllByProduct_Store_IdAndProduct_IdOrderByCreatedAtDesc(
                    Long storeId,
                    Long productId
            );

    List<InventoryMovement> findByProduct_Store_IdAndProduct_IdOrderByCreatedAtDesc(
            Long storeId, Long productId, Pageable pageable);

    long countByProduct_Store_IdAndProduct_Id(Long storeId, Long productId);

    Optional<InventoryMovement>
            findBySourceAndExternalReference(
                    InventoryMovementSource source,
                    String externalReference
            );

    boolean existsBySourceAndExternalReference(
            InventoryMovementSource source,
            String externalReference
    );
}
