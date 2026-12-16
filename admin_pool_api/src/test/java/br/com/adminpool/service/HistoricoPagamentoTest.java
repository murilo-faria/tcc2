package br.com.adminpool.service;

import br.com.adminpool.model.*;
import br.com.adminpool.repository.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HistoricoPagamentoTest {
 @Test void baixaTotalAntigaNaoApareceComoAbateParcial() {
  var item = item("280", "280", StatusItemCobranca.PAGO);
  var linhas = historico(item, baixa(item, "280", "PARCIAL:antigo"));
  assertEquals(1, linhas.size());
  assertFalse(linhas.getFirst().descricao().contains("Abate parcial"));
  assertEquals("PAGO", linhas.getFirst().status());
 }
 @Test void baixaRealmenteParcialContinuaIdentificada() {
  var item = item("280", "100", StatusItemCobranca.PARCIAL);
  var linhas = historico(item, baixa(item, "100", "PARCIAL:antigo"));
  assertEquals(1, linhas.size());
  assertTrue(linhas.getFirst().descricao().startsWith("Abate parcial"));
 }
 private java.util.List<br.com.adminpool.dto.LinhaHistoricoCobranca> historico(ItemCobranca item, BaixaItemCobranca baixa) {
  var cobrancas = mock(CobrancaRepository.class); var clientes = mock(ClienteRepository.class);
  var itens = mock(ItemCobrancaRepository.class); var baixas = mock(BaixaItemCobrancaRepository.class);
  when(itens.findByCobrancaClienteIdOrderByCobrancaReferenciaAscDataLancamentoAscIdAsc(1L)).thenReturn(List.of(item));
  when(baixas.findByItem_Cobranca_Cliente_IdOrderByDataPagamentoDesc(1L)).thenReturn(List.of(baixa));
  return new CobrancaService(cobrancas, clientes, itens, baixas, mock(PiscinaRepository.class), mock(PedidoProdutoRepository.class)).listarHistoricoCliente(1L, false, true);
 }
 private ItemCobranca item(String original, String pago, StatusItemCobranca status) {
  var c = new CobrancaMensal(); c.setReferencia("2026-12"); c.setVencimento(LocalDate.of(2026,12,10));
  var i = new ItemCobranca(); i.setId(1L); i.setCobranca(c); i.setDescricao("Mensalidade"); i.setTipo(TipoLancamentoCobranca.MENSALIDADE); i.setValorOriginal(new BigDecimal(original)); i.setValorPago(new BigDecimal(pago)); i.setStatus(status); return i;
 }
 private BaixaItemCobranca baixa(ItemCobranca item, String valor, String grupo) {
  var b = new BaixaItemCobranca(); b.setId(1L); b.setItem(item); b.setValor(new BigDecimal(valor)); b.setGrupoPagamento(grupo); b.setDataPagamento(LocalDateTime.of(2026,12,10,12,0)); return b;
 }
}
