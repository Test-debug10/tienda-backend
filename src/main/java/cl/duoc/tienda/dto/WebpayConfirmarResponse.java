package cl.duoc.tienda.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WebpayConfirmarResponse(
        boolean aprobada,
        String mensaje,
        OrdenDTO orden,
        Transaccion transaccion
) {
    public record Transaccion(
            String buyOrder,
            String authorizationCode,
            double amount,
            String cardLast4
    ) {
    }
}
