package cl.duoc.tienda.service;

import cl.duoc.tienda.dto.OrdenRequest;
import cl.duoc.tienda.dto.WebpayConfirmarResponse;
import cl.duoc.tienda.dto.WebpayCrearResponse;
import cl.duoc.tienda.exception.StockInsuficienteException;
import cl.duoc.tienda.model.DetalleOrden;
import cl.duoc.tienda.model.EstadoOrden;
import cl.duoc.tienda.model.Orden;
import cl.duoc.tienda.model.Producto;
import cl.duoc.tienda.model.Usuario;
import cl.duoc.tienda.repository.OrdenRepository;
import cl.duoc.tienda.repository.ProductoRepository;
import cl.transbank.model.CardDetail;
import cl.transbank.webpay.webpayplus.WebpayPlus;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCommitResponse;
import cl.transbank.webpay.webpayplus.responses.WebpayPlusTransactionCreateResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebpayServiceTest {

    @Mock
    private OrdenRepository ordenRepository;
    @Mock
    private ProductoRepository productoRepository;
    @Mock
    private UsuarioService usuarioService;
    @Mock
    private WebpayPlus.Transaction transaction;

    private WebpayService webpayService;

    private Producto producto;

    @BeforeEach
    void preparar() {
        webpayService = new WebpayService(
                ordenRepository, productoRepository, usuarioService, transaction, "http://frontend");
        producto = new Producto();
        producto.setId(8L);
        producto.setNombre("Teclado");
        producto.setPrecio(50000);
        producto.setPrecioOferta(40000);
        producto.setStock(5);

        Usuario usuario = new Usuario();
        usuario.setId(3L);
        usuario.setCorreo("cliente@example.com");
        lenient().when(usuarioService.buscarPorCorreo("cliente@example.com")).thenReturn(usuario);
        lenient().when(productoRepository.findById(8L)).thenReturn(Optional.of(producto));
        lenient().when(ordenRepository.save(any(Orden.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void creaOrdenPendienteConPrecioDeOfertaSinDescontarStock() throws Exception {
        when(ordenRepository.saveAndFlush(any(Orden.class))).thenAnswer(invocation -> {
            Orden orden = invocation.getArgument(0);
            orden.setId(35L);
            return orden;
        });
        WebpayPlusTransactionCreateResponse createResponse = new WebpayPlusTransactionCreateResponse();
        createResponse.setUrl("webpay-url");
        createResponse.setToken("webpay-token");
        when(transaction.create(any(), any(), anyDouble(), any())).thenReturn(createResponse);

        WebpayCrearResponse resultado = webpayService.crear(pedido(2), "cliente@example.com");

        ArgumentCaptor<Orden> ordenCaptor = ArgumentCaptor.forClass(Orden.class);
        verify(ordenRepository).saveAndFlush(ordenCaptor.capture());
        Orden orden = ordenCaptor.getValue();
        assertEquals(EstadoOrden.PENDIENTE, orden.getEstado());
        assertEquals(80000, orden.getTotal());
        assertEquals("ORD-z", orden.getBuyOrder());
        assertEquals("webpay-token", orden.getWebpayToken());
        assertEquals(5, producto.getStock());
        assertEquals("webpay-url", resultado.url());
        assertEquals("webpay-token", resultado.token());
        assertEquals(35L, resultado.ordenId());
        verify(productoRepository, never()).save(any(Producto.class));
    }

    @Test
    void pagoAprobadoDescuentaStockYUnaConfirmacionRepetidaNoLoVuelveADescontar() throws Exception {
        Orden orden = ordenPendiente();
        when(ordenRepository.findByWebpayTokenForUpdate("webpay-token")).thenReturn(Optional.of(orden));
        when(productoRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(producto));
        when(transaction.commit("webpay-token")).thenReturn(respuestaAprobada(orden));

        WebpayConfirmarResponse primera = webpayService.confirmar("webpay-token");
        WebpayConfirmarResponse repetida = webpayService.confirmar("webpay-token");

        assertTrue(primera.aprobada());
        assertEquals(3, producto.getStock());
        assertEquals(EstadoOrden.PAGADA, orden.getEstado());
        assertEquals("AUTH-123", orden.getCodigoAutorizacion());
        assertEquals("1234", primera.transaccion().cardLast4());
        assertTrue(repetida.aprobada());
        verify(transaction, times(1)).commit("webpay-token");
        verify(productoRepository, times(1)).save(producto);
    }

    @Test
    void pagoRechazadoNoDescuentaStock() throws Exception {
        Orden orden = ordenPendiente();
        when(ordenRepository.findByWebpayTokenForUpdate("webpay-token")).thenReturn(Optional.of(orden));
        WebpayPlusTransactionCommitResponse response = new WebpayPlusTransactionCommitResponse();
        response.setResponseCode((byte) 4);
        response.setStatus("FAILED");
        response.setBuyOrder(orden.getBuyOrder());
        response.setAmount(80000);
        when(transaction.commit("webpay-token")).thenReturn(response);

        WebpayConfirmarResponse resultado = webpayService.confirmar("webpay-token");

        assertFalse(resultado.aprobada());
        assertEquals("Transacción rechazada por Transbank", resultado.mensaje());
        assertEquals(EstadoOrden.RECHAZADA, orden.getEstado());
        assertEquals(5, producto.getStock());
        verify(productoRepository, never()).save(any(Producto.class));
    }

    @Test
    void rechazaOrdenSinStockAntesDeGuardarlaConMensajeParaElCliente() throws Exception {
        producto.setStock(1);

        StockInsuficienteException error = assertThrows(StockInsuficienteException.class,
                () -> webpayService.crear(pedido(2), "cliente@example.com"));

        assertEquals("Stock insuficiente para el producto 'Teclado'. Stock disponible: 1", error.getMessage());
        verify(ordenRepository, never()).saveAndFlush(any(Orden.class));
        verify(transaction, never()).create(any(), any(), anyDouble(), any());
        assertEquals(1, producto.getStock());
    }

    @Test
    void alConfirmarPagoAprobadoVuelveAValidarTodoElStockAntesDeDescontar() throws Exception {
        producto.setStock(1);
        Orden orden = ordenPendiente();
        when(ordenRepository.findByWebpayTokenForUpdate("webpay-token")).thenReturn(Optional.of(orden));
        when(productoRepository.findByIdForUpdate(8L)).thenReturn(Optional.of(producto));
        when(transaction.commit("webpay-token")).thenReturn(respuestaAprobada(orden));

        StockInsuficienteException error = assertThrows(StockInsuficienteException.class,
                () -> webpayService.confirmar("webpay-token"));

        assertEquals("Stock insuficiente para el producto 'Teclado'. Stock disponible: 1", error.getMessage());
        assertEquals(1, producto.getStock());
        assertEquals(EstadoOrden.PENDIENTE, orden.getEstado());
        verify(productoRepository, never()).save(any(Producto.class));
        verify(ordenRepository, never()).save(any(Orden.class));
    }

    private OrdenRequest pedido(int cantidad) {
        return new OrdenRequest(
                "Cliente", "Prueba", "cliente@example.com", "Calle 123",
                null, "Metropolitana", "Santiago", null,
                List.of(new OrdenRequest.Item(8L, cantidad))
        );
    }

    private Orden ordenPendiente() {
        Orden orden = new Orden();
        orden.setId(35L);
        orden.setBuyOrder("ORD-z");
        orden.setWebpayToken("webpay-token");
        orden.setEstado(EstadoOrden.PENDIENTE);
        orden.setTotal(80000);
        DetalleOrden detalle = new DetalleOrden();
        detalle.setProducto(producto);
        detalle.setNombreProducto("Teclado");
        detalle.setCantidad(2);
        detalle.setPrecioUnitario(40000);
        detalle.setSubtotal(80000);
        orden.agregarDetalle(detalle);
        return orden;
    }

    private WebpayPlusTransactionCommitResponse respuestaAprobada(Orden orden) {
        WebpayPlusTransactionCommitResponse response = new WebpayPlusTransactionCommitResponse();
        response.setResponseCode((byte) 0);
        response.setStatus("AUTHORIZED");
        response.setBuyOrder(orden.getBuyOrder());
        response.setAmount(orden.getTotal());
        response.setAuthorizationCode("AUTH-123");
        response.setCardDetail(new CardDetail("1234"));
        return response;
    }
}
