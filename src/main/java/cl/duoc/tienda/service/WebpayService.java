package cl.duoc.tienda.service;

import cl.duoc.tienda.dto.OrdenDTO;
import cl.duoc.tienda.dto.OrdenRequest;
import cl.duoc.tienda.dto.WebpayConfirmarResponse;
import cl.duoc.tienda.dto.WebpayCrearResponse;
import cl.duoc.tienda.exception.RecursoNoEncontradoException;
import cl.duoc.tienda.exception.StockInsuficienteException;
import cl.duoc.tienda.exception.WebpayIntegracionException;
import cl.duoc.tienda.model.DetalleOrden;
import cl.duoc.tienda.model.EstadoOrden;
import cl.duoc.tienda.model.Orden;
import cl.duoc.tienda.model.Producto;
import cl.duoc.tienda.model.Usuario;
import cl.duoc.tienda.repository.OrdenRepository;
import cl.duoc.tienda.repository.ProductoRepository;
import cl.transbank.model.CardDetail;
import cl.transbank.webpay.exception.TransactionCommitException;
import cl.transbank.webpay.exception.TransactionCreateException;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCommitResponse;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCreateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

@Service
public class WebpayService {

    private static final Logger logger = LoggerFactory.getLogger(WebpayService.class);
    private static final String MENSAJE_RECHAZO = "Transacción rechazada por Transbank";

    private final OrdenRepository ordenRepository;
    private final ProductoRepository productoRepository;
    private final UsuarioService usuarioService;
    private final WebpayPlus.Transaction transaction;
    private final String frontendUrl;

    public WebpayService(OrdenRepository ordenRepository,
                         ProductoRepository productoRepository,
                         UsuarioService usuarioService,
                         WebpayPlus.Transaction transaction,
                         @Value("${app.frontend.url}") String frontendUrl) {
        this.ordenRepository = ordenRepository;
        this.productoRepository = productoRepository;
        this.usuarioService = usuarioService;
        this.transaction = transaction;
        this.frontendUrl = frontendUrl;
    }

    @Transactional
    public WebpayCrearResponse crear(OrdenRequest datos, String correoUsuario) {
        Usuario usuario = usuarioService.buscarPorCorreo(correoUsuario);
        Map<Long, Integer> cantidades = new LinkedHashMap<>();
        for (OrdenRequest.Item item : datos.items()) {
            cantidades.merge(item.productoId(), item.cantidad(), Math::addExact);
        }

        Orden orden = new Orden();
        orden.setUsuario(usuario);
        orden.setNombre(datos.nombre().trim());
        orden.setApellidos(datos.apellidos().trim());
        orden.setCorreo(datos.correo().trim().toLowerCase());
        orden.setCalle(datos.calle().trim());
        orden.setDepartamento(datos.departamento());
        orden.setRegion(datos.region());
        orden.setComuna(datos.comuna());
        orden.setIndicaciones(datos.indicaciones());
        orden.setEstado(EstadoOrden.PENDIENTE);

        int total = 0;
        for (Map.Entry<Long, Integer> entrada : cantidades.entrySet()) {
            Producto producto = productoRepository.findById(entrada.getKey())
                    .orElseThrow(() -> new RecursoNoEncontradoException(
                            "Producto " + entrada.getKey() + " no encontrado"));
            int cantidad = entrada.getValue();
            if (producto.getStock() < cantidad) {
                throw stockInsuficiente(producto);
            }

            int precioUnitario = producto.getPrecioOferta() != null
                    ? producto.getPrecioOferta()
                    : producto.getPrecio();
            int subtotal = Math.multiplyExact(precioUnitario, cantidad);
            total = Math.addExact(total, subtotal);

            DetalleOrden detalle = new DetalleOrden();
            detalle.setProducto(producto);
            detalle.setNombreProducto(producto.getNombre());
            detalle.setCantidad(cantidad);
            detalle.setPrecioUnitario(precioUnitario);
            detalle.setSubtotal(subtotal);
            orden.agregarDetalle(detalle);
        }
        orden.setTotal(total);

        orden = ordenRepository.saveAndFlush(orden);
        if (orden.getId() == null) {
            throw new IllegalStateException("No fue posible generar el identificador de la orden");
        }
        orden.setBuyOrder("ORD-" + Long.toString(orden.getId(), 36));

        WebpayPlusTransactionCreateResponse response;
        try {
            response = transaction.create(
                    orden.getBuyOrder(),
                    UUID.randomUUID().toString(),
                    orden.getTotal(),
                    retornoUrl()
            );
        } catch (IOException | TransactionCreateException ex) {
            throw new WebpayIntegracionException("No fue posible iniciar el pago en Transbank", ex);
        }

        if (response.getToken() == null || response.getToken().isBlank()
                || response.getUrl() == null || response.getUrl().isBlank()) {
            throw new WebpayIntegracionException(
                    "Transbank devolvió una respuesta incompleta al iniciar el pago",
                    new IllegalStateException("Respuesta de creación sin URL o token")
            );
        }
        orden.setWebpayToken(response.getToken());
        ordenRepository.save(orden);
        return new WebpayCrearResponse(response.getUrl(), response.getToken(), orden.getId());
    }

    @Transactional
    public WebpayConfirmarResponse confirmar(String tokenWs) {
        Orden orden = ordenRepository.findByWebpayTokenForUpdate(tokenWs)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe una orden para este token"));

        if (orden.getEstado() == EstadoOrden.PAGADA) {
            return new WebpayConfirmarResponse(true, null, OrdenDTO.desde(orden), null);
        }
        if (orden.getEstado() != EstadoOrden.PENDIENTE) {
            return rechazada();
        }

        WebpayPlusTransactionCommitResponse response;
        try {
            response = transaction.commit(tokenWs);
        } catch (IOException | TransactionCommitException ex) {
            logger.warn("Falló la confirmación de la transacción Webpay para la orden {}", orden.getId(), ex);
            orden.setEstado(EstadoOrden.RECHAZADA);
            ordenRepository.save(orden);
            return rechazada();
        }

        boolean aprobada = response.getResponseCode() == 0
                && "AUTHORIZED".equals(response.getStatus())
                && Objects.equals(orden.getBuyOrder(), response.getBuyOrder())
                && BigDecimal.valueOf(response.getAmount())
                .compareTo(BigDecimal.valueOf(orden.getTotal())) == 0;
        if (!aprobada) {
            orden.setEstado(EstadoOrden.RECHAZADA);
            ordenRepository.save(orden);
            return rechazada();
        }

        Map<Long, Integer> cantidadesPorProducto = new TreeMap<>();
        for (DetalleOrden detalle : orden.getDetalles()) {
            if (detalle.getProducto() != null) {
                cantidadesPorProducto.merge(
                        detalle.getProducto().getId(),
                        detalle.getCantidad(),
                        Math::addExact
                );
            }
        }

        Map<Long, Producto> productosAActualizar = new LinkedHashMap<>();
        for (Map.Entry<Long, Integer> entrada : cantidadesPorProducto.entrySet()) {
            Producto producto = productoRepository.findByIdForUpdate(entrada.getKey())
                    .orElseThrow(() -> new RecursoNoEncontradoException(
                            "Producto " + entrada.getKey() + " no encontrado"));
            if (producto.getStock() < entrada.getValue()) {
                throw stockInsuficiente(producto);
            }
            productosAActualizar.put(entrada.getKey(), producto);
        }

        for (Map.Entry<Long, Producto> entrada : productosAActualizar.entrySet()) {
            Producto producto = entrada.getValue();
            producto.setStock(producto.getStock() - cantidadesPorProducto.get(entrada.getKey()));
            productoRepository.save(producto);
        }

        orden.setEstado(EstadoOrden.PAGADA);
        orden.setCodigoAutorizacion(response.getAuthorizationCode());
        ordenRepository.save(orden);
        CardDetail cardDetail = response.getCardDetail();
        String cardLast4 = cardDetail != null && cardDetail.getCardNumber() != null
                ? cardDetail.getCardNumber()
                : "";
        WebpayConfirmarResponse.Transaccion transaccion = new WebpayConfirmarResponse.Transaccion(
                response.getBuyOrder(),
                response.getAuthorizationCode(),
                response.getAmount(),
                cardLast4
        );
        return new WebpayConfirmarResponse(true, null, OrdenDTO.desde(orden), transaccion);
    }

    private WebpayConfirmarResponse rechazada() {
        return new WebpayConfirmarResponse(false, MENSAJE_RECHAZO, null, null);
    }

    private StockInsuficienteException stockInsuficiente(Producto producto) {
        return new StockInsuficienteException("Stock insuficiente para el producto '"
                + producto.getNombre() + "'. Stock disponible: " + producto.getStock());
    }

    private String retornoUrl() {
        String baseUrl = frontendUrl.endsWith("/")
                ? frontendUrl.substring(0, frontendUrl.length() - 1)
                : frontendUrl;
        return baseUrl + "/webpay/retorno";
    }
}
