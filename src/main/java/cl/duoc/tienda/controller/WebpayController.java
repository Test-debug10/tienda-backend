package cl.duoc.tienda.controller;

import cl.duoc.tienda.dto.OrdenRequest;
import cl.duoc.tienda.dto.WebpayConfirmarRequest;
import cl.duoc.tienda.dto.WebpayConfirmarResponse;
import cl.duoc.tienda.dto.WebpayCrearResponse;
import cl.duoc.tienda.service.WebpayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/webpay")
@Tag(name = "Webpay Plus", description = "Pagos Webpay Plus en ambiente de integración")
public class WebpayController {

    private final WebpayService webpayService;

    public WebpayController(WebpayService webpayService) {
        this.webpayService = webpayService;
    }

    @PostMapping("/crear")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Crear una orden pendiente e iniciar el pago en Webpay")
    @ApiResponse(responseCode = "400", description = "Stock insuficiente para uno o más productos")
    public ResponseEntity<WebpayCrearResponse> crear(@Valid @RequestBody OrdenRequest datos,
                                                      Authentication autenticacion) {
        return ResponseEntity.ok(webpayService.crear(datos, autenticacion.getName()));
    }

    @PostMapping("/confirmar")
    @Operation(summary = "Confirmar el resultado del pago Webpay")
    @ApiResponse(responseCode = "400", description = "Stock insuficiente al confirmar el pago")
    public WebpayConfirmarResponse confirmar(@Valid @RequestBody WebpayConfirmarRequest datos) {
        return webpayService.confirmar(datos.tokenWs());
    }
}
