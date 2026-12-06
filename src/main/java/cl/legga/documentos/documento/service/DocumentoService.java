
package cl.legga.documentos.documento.service;

import cl.legga.documentos.documento.entity.Documento;
import cl.legga.documentos.documento.entity.DocumentoRequisito;
import cl.legga.documentos.documento.repository.DocumentoRepository;
import cl.legga.documentos.documento.repository.DocumentoRequisitoRepository;
import cl.legga.documentos.outbox.OutboxEventService;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class DocumentoService {

        private final DocumentoRepository documentoRepository;
        private final DocumentoRequisitoRepository documentoRequisitoRepository;
        private final OutboxEventService outboxEventService;
        private final ObjectMapper objectMapper;

        public DocumentoService(
                        DocumentoRepository documentoRepository,
                        DocumentoRequisitoRepository documentoRequisitoRepository,
                        OutboxEventService outboxEventService,
                        ObjectMapper objectMapper) {

                this.documentoRepository = documentoRepository;
                this.documentoRequisitoRepository = documentoRequisitoRepository;
                this.outboxEventService = outboxEventService;
                this.objectMapper = objectMapper;
        }

        @Transactional(readOnly = true)
        public List<Documento> listarTodos() {
                return documentoRepository.findAll();
        }

        @Transactional(readOnly = true)
        public Optional<Documento> buscarPorId(UUID id) {
                return documentoRepository.findById(id);
        }

        @Transactional(readOnly = true)
        public List<Documento> buscarPorLegajoId(UUID legajoId) {
                return documentoRepository.findByLegajoId(legajoId);
        }

        /**
         * Busca documentos próximos a vencer de una institución.
         */
        @Transactional(readOnly = true)
        public List<Documento> buscarProximosAVencer(
                        UUID institucionId,
                        LocalDate desde,
                        LocalDate hasta) {

                if (institucionId == null || desde == null || hasta == null) {
                        throw new IllegalArgumentException(
                                        "La institución y el período son obligatorios.");
                }

                if (hasta.isBefore(desde)) {
                        throw new IllegalArgumentException(
                                        "La fecha final no puede ser anterior a la inicial.");
                }

                return documentoRepository
                                .findByInstitucionIdAndEstadoAndFechaVencimientoBetween(
                                                institucionId,
                                                "ASOCIADO",
                                                desde,
                                                hasta);
        }

        /**
         * Busca documentos cuya fecha de vencimiento ya pasó.
         */
        @Transactional(readOnly = true)
        public List<Documento> buscarVencidos(
                        UUID institucionId,
                        LocalDate fecha) {

                if (institucionId == null || fecha == null) {
                        throw new IllegalArgumentException(
                                        "La institución y la fecha son obligatorias.");
                }

                return documentoRepository
                                .findByInstitucionIdAndEstadoAndFechaVencimientoBefore(
                                                institucionId,
                                                "ASOCIADO",
                                                fecha);
        }

        /**
         * Busca los documentos asociados a un requisito documental.
         */
        @Transactional(readOnly = true)
        public List<Documento> buscarPorRequisitoId(UUID requisitoId) {

                if (requisitoId == null) {
                        throw new IllegalArgumentException(
                                        "El requisito documental es obligatorio.");
                }

                return documentoRequisitoRepository.findByRequisitoId(requisitoId)
                                .stream()
                                .map(DocumentoRequisito::getDocumentoId)
                                .map(documentoRepository::findById)
                                .flatMap(Optional::stream)
                                .filter(documento -> "ASOCIADO".equals(documento.getEstado()))
                                .toList();
        }

        /**
         * Recupera todos los requisitos asociados a un documento.
         */
        @Transactional(readOnly = true)
        public List<UUID> obtenerRequisitoIds(UUID documentoId) {

                if (documentoId == null) {
                        throw new IllegalArgumentException(
                                        "El documento es obligatorio.");
                }

                return documentoRequisitoRepository.findByDocumentoId(documentoId)
                                .stream()
                                .map(DocumentoRequisito::getRequisitoId)
                                .toList();
        }

        @Transactional
        public Documento guardar(Documento documento) {
                return documentoRepository.save(documento);
        }

        @Transactional
        public Documento guardarDocumentoCargado(
                        Documento documento,
                        UUID requisitoId,
                        String actorId) {

                if (documento == null) {
                        throw new IllegalArgumentException(
                                        "El documento es obligatorio.");
                }

                if (requisitoId == null) {
                        throw new IllegalArgumentException(
                                        "El requisito documental es obligatorio.");
                }

                if (documento.getInstitucionId() == null) {
                        throw new IllegalArgumentException(
                                        "La institución del documento es obligatoria.");
                }

                if (documento.getLegajoId() == null) {
                        throw new IllegalArgumentException(
                                        "El legajo del documento es obligatorio.");
                }

                if (actorId == null || actorId.isBlank()) {
                        throw new IllegalArgumentException(
                                        "El usuario que realiza la carga es obligatorio.");
                }

                Documento documentoGuardado = documentoRepository.save(documento);

                DocumentoRequisito asociacion = new DocumentoRequisito();
                asociacion.setDocumentoId(documentoGuardado.getId());
                asociacion.setRequisitoId(requisitoId);

                documentoRequisitoRepository.save(asociacion);

                Map<String, Object> payload = new LinkedHashMap<>();

                payload.put("documentoId", documentoGuardado.getId().toString());
                payload.put("legajoId", documentoGuardado.getLegajoId().toString());
                payload.put("institucionId", documentoGuardado.getInstitucionId().toString());
                payload.put("requisitoId", requisitoId.toString());
                payload.put("actorId", actorId);
                payload.put("estado", documentoGuardado.getEstado());
                payload.put("nombreOriginal", documentoGuardado.getNombreOriginal());
                payload.put("tipoMime", documentoGuardado.getTipoMime());
                payload.put("tamanoBytes", documentoGuardado.getTamanoBytes());
                payload.put("occurredAt", documentoGuardado.getCreatedAt().toString());

                final String payloadJson;

                try {
                        payloadJson = objectMapper.writeValueAsString(payload);
                } catch (JsonProcessingException ex) {
                        throw new IllegalStateException(
                                        "No fue posible construir el payload del evento Outbox.",
                                        ex);
                }

                outboxEventService.registrarEvento(
                                "Legga.Documentos.Cargado",
                                "Documento",
                                documentoGuardado.getId(),
                                payloadJson);

                return documentoGuardado;
        }

        /**
         * Desvincula un documento y registra el evento de auditoría.
         */
        @Transactional
        public Optional<Documento> desvincular(UUID id, String actorId) {

                validarActor(actorId);

                return documentoRepository.findById(id)
                                .map(documento -> {

                                        documento.setEstado("DESVINCULADO");
                                        documento.setUpdatedAt(OffsetDateTime.now());

                                        Documento documentoGuardado = documentoRepository.save(documento);

                                        Map<String, Object> payload = construirPayloadAuditoria(
                                                        documentoGuardado,
                                                        actorId);

                                        registrarEvento(
                                                        "Legga.Documentos.Desvinculado",
                                                        documentoGuardado.getId(),
                                                        payload);

                                        return documentoGuardado;
                                });
        }

        /**
         * Actualiza el nombre visible y registra el evento de auditoría.
         */
        @Transactional
        public Optional<Documento> actualizarNombreVisible(
                        UUID id,
                        String nombreVisible,
                        String actorId) {

                validarActor(actorId);

                if (nombreVisible == null || nombreVisible.isBlank()) {
                        throw new IllegalArgumentException(
                                        "El nombre visible no puede estar vacío.");
                }

                if (nombreVisible.length() > 255) {
                        throw new IllegalArgumentException(
                                        "El nombre visible no puede superar los 255 caracteres.");
                }

                return documentoRepository.findById(id)
                                .map(documento -> {

                                        String nombreAnterior = documento.getNombreVisible();

                                        documento.setNombreVisible(nombreVisible.trim());
                                        documento.setUpdatedAt(OffsetDateTime.now());

                                        Documento documentoGuardado = documentoRepository.save(documento);

                                        Map<String, Object> payload = construirPayloadAuditoria(
                                                        documentoGuardado,
                                                        actorId);

                                        payload.put("nombreAnterior", nombreAnterior);
                                        payload.put("nombreNuevo",
                                                        documentoGuardado.getNombreVisible());

                                        registrarEvento(
                                                        "Legga.Documentos.Renombrado",
                                                        documentoGuardado.getId(),
                                                        payload);

                                        return documentoGuardado;
                                });
        }

        /**
         * Registra la generación de un enlace temporal de descarga.
         */
        @Transactional
        public void registrarDescarga(UUID id, String actorId) {

                validarActor(actorId);

                Documento documento = documentoRepository.findById(id)
                                .orElseThrow(() -> new IllegalArgumentException(
                                                "El documento no existe."));

                Map<String, Object> payload = construirPayloadAuditoria(documento, actorId);

                registrarEvento(
                                "Legga.Documentos.Descargado",
                                documento.getId(),
                                payload);
        }

        /**
         * Valida que exista un usuario autenticado para la operación.
         */
        private void validarActor(String actorId) {

                if (actorId == null || actorId.isBlank()) {
                        throw new IllegalArgumentException(
                                        "El usuario que realiza la operación es obligatorio.");
                }
        }

        /**
         * Construye los datos comunes de los eventos de auditoría.
         */
        private Map<String, Object> construirPayloadAuditoria(
                        Documento documento,
                        String actorId) {

                Map<String, Object> payload = new LinkedHashMap<>();

                payload.put("documentoId", documento.getId().toString());
                payload.put("legajoId", documento.getLegajoId() != null
                                ? documento.getLegajoId().toString()
                                : null);
                payload.put("institucionId", documento.getInstitucionId() != null
                                ? documento.getInstitucionId().toString()
                                : null);
                payload.put("actorId", actorId);
                payload.put("estado", documento.getEstado());
                payload.put("occurredAt", OffsetDateTime.now().toString());

                return payload;
        }

        /**
         * Serializa el payload y registra el evento en Outbox.
         */
        private void registrarEvento(
                        String eventType,
                        UUID documentoId,
                        Map<String, Object> payload) {

                final String payloadJson;

                try {
                        payloadJson = objectMapper.writeValueAsString(payload);
                } catch (JsonProcessingException ex) {
                        throw new IllegalStateException(
                                        "No fue posible construir el payload del evento Outbox.",
                                        ex);
                }

                outboxEventService.registrarEvento(
                                eventType,
                                "Documento",
                                documentoId,
                                payloadJson);
        }
}
