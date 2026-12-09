package com.rodrigogalvao.transaction.repository;

import com.rodrigogalvao.transaction.dto.TransactionResponse;
import com.rodrigogalvao.transaction.entity.Transaction;
import com.rodrigogalvao.transaction.model.TransactionStatus;
import com.rodrigogalvao.transaction.model.TransactionType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public class TransactionRepository {

    private final JpaTransactionRepository jpaRepository;
    private final TransactionReservationWriter reservationWriter;

    public TransactionRepository(JpaTransactionRepository jpaRepository,
                                 TransactionReservationWriter reservationWriter) {
        this.jpaRepository = jpaRepository;
        this.reservationWriter = reservationWriter;
    }

    public Optional<TransactionResponse> findByTransactionId(String transactionId) {
        return jpaRepository.findByTransactionId(transactionId)
                .map(this::toResponse);
    }

    public boolean reserve(String transactionId, TransactionType type, String accountId, BigDecimal amount) {
        Transaction reservation = new Transaction(transactionId, type, accountId, amount,
                TransactionStatus.PENDING, null, LocalDateTime.now());
        try {
            reservationWriter.insert(reservation);
            return true;
        } catch (DataIntegrityViolationException ex) {
            if (isUniqueConstraintViolation(ex)) {
                return false;
            }
            throw ex;
        }
    }

    @Transactional
    public boolean completeReservation(String transactionId, TransactionResponse response) {
        return jpaRepository.completeReservation(transactionId, TransactionStatus.valueOf(response.getStatus()),
                response.getReason(), TransactionStatus.PENDING) == 1;
    }

    @Transactional
    public boolean expirePendingReservation(String transactionId, LocalDateTime expiredBefore, String reason) {
        return jpaRepository.expirePendingReservation(transactionId, TransactionStatus.ERROR, reason,
                TransactionStatus.PENDING, expiredBefore) == 1;
    }

    @Transactional
    public void save(String transactionId, TransactionType type, String accountId,
                     BigDecimal amount, TransactionResponse response) {
        jpaRepository.save(new Transaction(transactionId, type, accountId, amount,
                TransactionStatus.valueOf(response.getStatus()), response.getReason(), LocalDateTime.now()));
    }

    private TransactionResponse toResponse(Transaction entity) {
        return new TransactionResponse(
                entity.getTransactionId(),
                entity.getStatus().name(),
                entity.getReason());
    }

    private boolean isUniqueConstraintViolation(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException && "23505".equals(sqlException.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
