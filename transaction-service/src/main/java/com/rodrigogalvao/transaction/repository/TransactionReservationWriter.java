package com.rodrigogalvao.transaction.repository;

import com.rodrigogalvao.transaction.entity.Transaction;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class TransactionReservationWriter {

    private final EntityManager entityManager;

    public TransactionReservationWriter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insert(Transaction reservation) {
        entityManager.persist(reservation);
        entityManager.flush();
    }
}
