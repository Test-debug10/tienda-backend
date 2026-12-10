package cl.duoc.tienda.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ManejadorErroresTest {

    @Test
    void stockInsuficienteDevuelveBadRequestConMensajeExacto() {
        String mensaje = "Stock insuficiente para el producto 'Teclado'. Stock disponible: 0";

        var respuesta = new ManejadorErrores()
                .stockInsuficiente(new StockInsuficienteException(mensaje));

        assertEquals(HttpStatus.BAD_REQUEST, respuesta.getStatusCode());
        assertEquals(Map.of("mensaje", mensaje), respuesta.getBody());
    }
}
