package br.com.adminpool.service;

import br.com.adminpool.model.*;
import br.com.adminpool.repository.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReativacaoCobrancaTest {
    @Test void impedeDuplicarMensalidadeExistente() {
        var repositorio = mock(CobrancaRepository.class);
        var itens = mock(ItemCobrancaRepository.class);
        var cliente = new Cliente(); cliente.setId(7L);
        var cobranca = new CobrancaMensal(); cobranca.setId(3L);
        LocalDate data = LocalDate.now(); cobranca.setVencimento(data);
        when(repositorio.findByClienteIdAndReferencia(7L, YearMonth.from(data).toString())).thenReturn(Optional.of(cobranca));
        when(itens.findByCobrancaIdAndTipo(3L, TipoLancamentoCobranca.MENSALIDADE)).thenReturn(List.of(new ItemCobranca()));
        var service = new CobrancaService(repositorio, mock(ClienteRepository.class), itens,
                mock(BaixaItemCobrancaRepository.class), mock(PiscinaRepository.class), mock(PedidoProdutoRepository.class));
        assertThrows(ResponseStatusException.class, () -> service.validarReativacao(cliente, data));
        verify(itens, never()).save(any());
    }
    @Test void recuperaMensalidadeCanceladaComResponsavelAtual() {
        var repo = mock(CobrancaRepository.class); var itens = mock(ItemCobrancaRepository.class);
        var piscinas = mock(PiscinaRepository.class); var baixas = mock(BaixaItemCobrancaRepository.class);
        var cliente = new Cliente(); cliente.setId(7L);
        var responsavel = new Funcionario(); responsavel.setId(12L);
        var piscina = new Piscina(); piscina.setResponsavel(responsavel); piscina.setValorMensalidade(new java.math.BigDecimal("260"));
        LocalDate data = LocalDate.now().withDayOfMonth(10);
        var cobranca = new CobrancaMensal(); cobranca.setId(3L); cobranca.setCliente(cliente);
        cobranca.setReferencia(YearMonth.from(data).toString()); cobranca.setVencimento(data);
        var item = new ItemCobranca(); item.setId(4L); item.setCobranca(cobranca);
        item.setTipo(TipoLancamentoCobranca.MENSALIDADE); item.setStatus(StatusItemCobranca.CANCELADO);
        item.setValorOriginal(new java.math.BigDecimal("200")); item.setValorPago(java.math.BigDecimal.ZERO);
        when(repo.findByClienteIdAndReferencia(7L, cobranca.getReferencia())).thenReturn(Optional.of(cobranca));
        when(itens.findByCobrancaIdAndTipo(3L, TipoLancamentoCobranca.MENSALIDADE)).thenReturn(List.of(item));
        when(itens.findByCobrancaIdOrderByDataLancamentoAscIdAsc(3L)).thenReturn(List.of(item));
        when(piscinas.findByClienteIdOrderByNome(7L)).thenReturn(List.of(piscina));
        var service = new CobrancaService(repo, mock(ClienteRepository.class), itens, baixas, piscinas, mock(PedidoProdutoRepository.class));
        assertDoesNotThrow(() -> service.validarReativacao(cliente, data));
        service.gerarMensalidadeNaReativacao(cliente, data);
        assertEquals(StatusItemCobranca.PENDENTE, item.getStatus());
        assertEquals(responsavel, item.getResponsavelReferencia());
        assertEquals(0, item.getValorOriginal().compareTo(new java.math.BigDecimal("260")));
        assertEquals(data, cobranca.getVencimento());
        verify(baixas, never()).deleteByItemId(anyLong());
    }
    @Test void aceitaMesSemCobranca() {
        var repo = mock(CobrancaRepository.class);
        var cliente = new Cliente(); cliente.setId(7L);
        var service = new CobrancaService(repo, mock(ClienteRepository.class), mock(ItemCobrancaRepository.class),
                mock(BaixaItemCobrancaRepository.class), mock(PiscinaRepository.class), mock(PedidoProdutoRepository.class));
        assertDoesNotThrow(() -> service.validarReativacao(cliente, LocalDate.now()));
    }
}
