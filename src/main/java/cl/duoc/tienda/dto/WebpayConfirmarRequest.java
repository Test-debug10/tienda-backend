package cl.duoc.tienda.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

public record WebpayConfirmarRequest(
        @JsonProperty("token_ws")
        @NotBlank String tokenWs
) {
}
