package cl.duoc.ms_vidasalud_appointments.messaging.kafka;

import cl.duoc.ms_vidasalud_appointments.config.TraceIdFilter;
import cl.duoc.ms_vidasalud_appointments.messaging.event.AtencionEstadoCambiadoEvent;
import cl.duoc.ms_vidasalud_appointments.messaging.kafka.dto.ActorEvento;
import cl.duoc.ms_vidasalud_appointments.messaging.kafka.dto.EventoAtencion;
import cl.duoc.ms_vidasalud_appointments.messaging.kafka.dto.OrigenEvento;
import cl.duoc.ms_vidasalud_appointments.model.EstadoAtencion;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaPublicadorEventosTest {

    private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-11-10T12:00:00Z"), ZoneId.of("America/Santiago"));
    private static final String TOPICO = "appointments.events";

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, EventoAtencion> template = mock(KafkaTemplate.class);
    private final KafkaPublicadorEventos publicador = new KafkaPublicadorEventos(template, RELOJ,
            new OrigenPeticion("ms-vidasalud-appointments"), TOPICO);

    @Test
    void publicaEnElTopicoConElAtencionIdComoKeyYElEnvelopeCompleto() {
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        MDC.put(TraceIdFilter.MDC_KEY, "abc-123");
        try {
            publicador.publicar(evento(EstadoAtencion.CONFIRMADA, EstadoAtencion.SOLICITADA));
        } finally {
            MDC.remove(TraceIdFilter.MDC_KEY);
        }

        EventoAtencion mensaje = mensajeEnviado();
        assertThat(mensaje.version()).isEqualTo(EventoAtencion.VERSION_ACTUAL);
        assertThat(mensaje.eventId()).isNotBlank();
        assertThat(mensaje.type()).isEqualTo("APPOINTMENT_STATUS_CHANGED");
        assertThat(mensaje.timestamp()).isEqualTo(Instant.parse("2026-11-10T12:00:00Z"));
        assertThat(mensaje.correlationId()).isEqualTo("atencion-42");
        assertThat(mensaje.traceId()).isEqualTo("abc-123");
        assertThat(mensaje.payload().atencionId()).isEqualTo(42L);
        assertThat(mensaje.payload().estado()).isEqualTo("CONFIRMADA");
        assertThat(mensaje.payload().estadoAnterior()).isEqualTo("SOLICITADA");
        assertThat(mensaje.payload().actor()).isEqualTo(new ActorEvento("oid-op", "Olga Operadora", "Operador"));
        // Sin petición HTTP en curso (test unitario) la IP es null; el servicio siempre se informa.
        assertThat(mensaje.payload().origen()).isEqualTo(new OrigenEvento("ms-vidasalud-appointments", null));
    }

    @Test
    void sinEstadoAnteriorElTypeEsAppointmentCreated() {
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        publicador.publicar(evento(EstadoAtencion.SOLICITADA, null));

        EventoAtencion mensaje = mensajeEnviado();
        assertThat(mensaje.type()).isEqualTo("APPOINTMENT_CREATED");
        assertThat(mensaje.payload().estado()).isEqualTo("SOLICITADA");
        assertThat(mensaje.payload().estadoAnterior()).isNull();
        assertThat(mensaje.payload().actor().id()).isEqualTo("oid-op");
    }

    @Test
    void unaKafkaExceptionDeSpringNoSePropaga() {
        when(template.send(any(ProducerRecord.class))).thenThrow(new KafkaException("Send failed"));

        assertThatCode(() -> publicador.publicar(evento(EstadoAtencion.CONFIRMADA, EstadoAtencion.SOLICITADA)))
                .doesNotThrowAnyException();
    }

    @Test
    void unaKafkaExceptionDelClienteNoSePropaga() {
        when(template.send(any(ProducerRecord.class)))
                .thenThrow(new org.apache.kafka.common.KafkaException("Failed to construct kafka producer"));

        assertThatCode(() -> publicador.publicar(evento(EstadoAtencion.CONFIRMADA, EstadoAtencion.SOLICITADA)))
                .doesNotThrowAnyException();
    }

    @Test
    void unEnvioQueFallaEnElCallbackNoSePropaga() {
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker caído")));

        assertThatCode(() -> publicador.publicar(evento(EstadoAtencion.CONFIRMADA, EstadoAtencion.SOLICITADA)))
                .doesNotThrowAnyException();
    }

    @Test
    void elRecordLlevaLosMetadatosDelEventoComoHeaders() {
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        MDC.put(TraceIdFilter.MDC_KEY, "abc-123");
        try {
            publicador.publicar(evento(EstadoAtencion.CONFIRMADA, EstadoAtencion.SOLICITADA));
        } finally {
            MDC.remove(TraceIdFilter.MDC_KEY);
        }

        ProducerRecord<String, EventoAtencion> registro = registroEnviado();
        EventoAtencion mensaje = registro.value();
        assertThat(header(registro, "eventId")).isEqualTo(mensaje.eventId());
        assertThat(header(registro, "eventType")).isEqualTo("APPOINTMENT_STATUS_CHANGED");
        assertThat(header(registro, "eventVersion")).isEqualTo("1");
        assertThat(header(registro, "correlationId")).isEqualTo("atencion-42");
        assertThat(header(registro, "traceId")).isEqualTo("abc-123");
        assertThat(header(registro, "source")).isEqualTo("ms-vidasalud-appointments");
        assertThat(header(registro, "contentType")).isEqualTo("application/json");
    }

    @Test
    void sinTraceIdNoSeEnviaEseHeader() {
        when(template.send(any(ProducerRecord.class))).thenReturn(new CompletableFuture<>());

        publicador.publicar(evento(EstadoAtencion.SOLICITADA, null));

        assertThat(registroEnviado().headers().lastHeader("traceId")).isNull();
    }

    private EventoAtencion mensajeEnviado() {
        return registroEnviado().value();
    }

    @SuppressWarnings("unchecked")
    private ProducerRecord<String, EventoAtencion> registroEnviado() {
        ArgumentCaptor<ProducerRecord<String, EventoAtencion>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template).send(captor.capture());
        ProducerRecord<String, EventoAtencion> registro = captor.getValue();
        assertThat(registro.topic()).isEqualTo(TOPICO);
        assertThat(registro.key()).isEqualTo("42");
        return registro;
    }

    private static String header(ProducerRecord<?, ?> registro, String nombre) {
        Header header = registro.headers().lastHeader(nombre);
        assertThat(header).as("header " + nombre).isNotNull();
        return new String(header.value(), StandardCharsets.UTF_8);
    }

    private static AtencionEstadoCambiadoEvent evento(EstadoAtencion estado, EstadoAtencion estadoAnterior) {
        return new AtencionEstadoCambiadoEvent(42L, "Ana", "Dental", "Box 3",
                LocalDateTime.of(2026, 11, 20, 10, 30), estado, estadoAnterior,
                "oid-op", "Olga Operadora", "Operador");
    }
}
