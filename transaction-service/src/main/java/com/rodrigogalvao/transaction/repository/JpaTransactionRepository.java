package com.rodrigogalvao.transaction.repository;

import com.rodrigogalvao.transaction.entity.Transaction;
import com.rodrigogalvao.transaction.model.TransactionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface JpaTransactionRepository extends JpaRepository<Transaction, String> {

    Optional<Transaction> findByTransactionId(String transactionId);

    @Modifying
    @Query("""
            UPDATE Transaction t
            SET t.status = :status, t.reason = :reason
            WHERE t.transactionId = :transactionId AND t.status = :pendingStatus
            """)
    int completeReservation(@Param("transactionId") String transactionId,
                            @Param("status") TransactionStatus status,
                            @Param("reason") String reason,
                            @Param("pendingStatus") TransactionStatus pendingStatus);

    @Modifying
    @Query("""
            UPDATE Transaction t
            SET t.status = :errorStatus, t.reason = :reason
            WHERE t.transactionId = :transactionId
                AND t.status = :pendingStatus
                AND t.createdAt <= :expiredBefore
            """)
    int expirePendingReservation(@Param("transactionId") String transactionId,
                                 @Param("errorStatus") TransactionStatus errorStatus,
                                 @Param("reason") String reason,
                                 @Param("pendingStatus") TransactionStatus pendingStatus,
                                 @Param("expiredBefore") LocalDateTime expiredBefore);
}
