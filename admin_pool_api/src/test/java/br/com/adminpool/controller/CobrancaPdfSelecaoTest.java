package br.com.adminpool.controller;

import br.com.adminpool.dto.LinhaHistoricoCobranca;
import br.com.adminpool.dto.LinhaRelatorioPdf;
import br.com.adminpool.model.Cliente;
import br.com.adminpool.model.TipoLancamentoCobranca;
import br.com.adminpool.repository.*;
import br.com.adminpool.service.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CobrancaPdfSelecaoTest {
    @Test
    void pdfIncluiSomenteOsItensSelecionadosDoCliente() {
        var servico = mock(CobrancaService.class);
        var pdf = mock(RelatorioPdfService.class);
        var clientes = mock(ClienteRepository.class);
        var cliente = new Cliente();
        cliente.setNome("Cliente teste");
        when(clientes.findById(1L)).thenReturn(Optional.of(cliente));
        when(servico.listarHistoricoCliente(1L, true, false)).thenReturn(List.of(linha(1L, "Parcela 1"), linha(2L, "Parcela 2"), linha(3L, "Mensalidade")));
        var controller = new CobrancaController(servico, pdf, clientes, mock(PedidoProdutoRepository.class), mock(OrdemServicoRepository.class), mock(PedidoProdutoService.class), mock(OrdemServicoService.class), mock(CloroEmergencialRepository.class));
        controller.historicoClientePdf(1L, true, false, List.of(1L, 3L));
        verify(pdf).gerar(anyString(), eq("Itens selecionados"), argThat(linhas -> linhas.size() == 2 && linhas.stream().map(LinhaRelatorioPdf::getDescricao).anyMatch(d -> d.contains("Parcela 1")) && linhas.stream().noneMatch(l -> l.getDescricao().contains("Parcela 2"))));
    }

    private LinhaHistoricoCobranca linha(Long id, String descricao) {
        var data = LocalDate.of(2026, 12, 10);
        return new LinhaHistoricoCobranca(id, descricao, "2026-12", data, data, BigDecimal.TEN, BigDecimal.ZERO, "PENDENTE", false, false, TipoLancamentoCobranca.MENSALIDADE, null, data, "");
    }
}
