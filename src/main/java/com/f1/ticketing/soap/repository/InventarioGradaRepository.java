package com.f1.ticketing.soap.repository;

import com.f1.ticketing.soap.model.InventarioGrada;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface InventarioGradaRepository extends JpaRepository<InventarioGrada, Long> {

    /**
     * Busca todas las gradas para un evento específico.
     */
    List<InventarioGrada> findByCodigoEvento(String codigoEvento);

    /**
     * Busca una grada específica sin distinguir mayúsculas/minúsculas.
     */
    Optional<InventarioGrada> findByCodigoEventoAndTribunaIgnoreCase(String codigoEvento, String tribuna);

    /**
     * Busca una grada específica adquiriendo un bloqueo pesimista de escritura (SELECT ... FOR UPDATE)
     * para prevenir condiciones de carrera (Race Conditions / Overselling) bajo alta concurrencia.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM InventarioGrada g WHERE UPPER(g.codigoEvento) = UPPER(:codigoEvento) AND UPPER(g.tribuna) = UPPER(:tribuna)")
    Optional<InventarioGrada> findByCodigoEventoAndTribunaForUpdate(@Param("codigoEvento") String codigoEvento, @Param("tribuna") String tribuna);
}
