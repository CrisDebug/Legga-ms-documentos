
package cl.legga.documentos.documento.repository;

import cl.legga.documentos.documento.entity.Documento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.UUID;
import java.util.List;

@Repository
public interface DocumentoRepository extends JpaRepository<Documento, UUID> {

    List<Documento> findByLegajoId(UUID legajoId);

    // Consulta documentos próximos a vencer por institución.
    List<Documento> findByInstitucionIdAndEstadoAndFechaVencimientoBetween(
            UUID institucionId,
            String estado,
            LocalDate desde,
            LocalDate hasta);

    // Consulta documentos vencidos por institución.
    List<Documento> findByInstitucionIdAndEstadoAndFechaVencimientoBefore(
            UUID institucionId,
            String estado,
            LocalDate fecha);
}
