package cl.duoc.tienda.repository;

import cl.duoc.tienda.model.Orden;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrdenRepository extends JpaRepository<Orden, Long> {
    List<Orden> findAllByOrderByFechaDesc();
    List<Orden> findByUsuarioIdOrderByFechaDesc(Long usuarioId);
    boolean existsByUsuarioId(Long usuarioId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Orden o where o.webpayToken = :token")
    Optional<Orden> findByWebpayTokenForUpdate(@Param("token") String token);
}
