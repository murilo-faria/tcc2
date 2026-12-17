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
    @Test void aceitaMesSemCobranca() {
        var repo = mock(CobrancaRepository.class);
        var cliente = new Cliente(); cliente.setId(7L);
        var service = new CobrancaService(repo, mock(ClienteRepository.class), mock(ItemCobrancaRepository.class),
                mock(BaixaItemCobrancaRepository.class), mock(PiscinaRepository.class), mock(PedidoProdutoRepository.class));
        assertDoesNotThrow(() -> service.validarReativacao(cliente, LocalDate.now()));
    }
}
