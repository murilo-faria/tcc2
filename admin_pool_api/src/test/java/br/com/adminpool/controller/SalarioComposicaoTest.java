package br.com.adminpool.controller;

import br.com.adminpool.model.*;
import br.com.adminpool.repository.*;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SalarioComposicaoTest {
    @Test void misturaMensalidadesComResponsavelERegistrosAntigosSemOmitirClientes() {
        var funcionarios = mock(FuncionarioRepository.class); var piscinas = mock(PiscinaRepository.class);
        var cobrancas = mock(CobrancaRepository.class); var colaborador = new Funcionario(); colaborador.setId(1L);
        var a = new Cliente(); a.setId(1L); a.setNome("Willian"); a.setAtivo(true);
        var b = new Cliente(); b.setId(2L); b.setNome("Jorge"); b.setAtivo(true);
        var pa = new Piscina(); pa.setNome("A"); pa.setCliente(a); pa.setResponsavel(colaborador); pa.setValorMensalidade(new BigDecimal("260"));
        var pb = new Piscina(); pb.setNome("B"); pb.setCliente(b); pb.setResponsavel(colaborador); pb.setValorMensalidade(new BigDecimal("270"));
        var ca = new CobrancaMensal(); ca.setCliente(a); var ia = new ItemCobranca(); ia.setCobranca(ca); ia.setTipo(TipoLancamentoCobranca.MENSALIDADE); ia.setStatus(StatusItemCobranca.PENDENTE); ia.setValorOriginal(new BigDecimal("260")); ia.setResponsavelReferencia(colaborador); ca.setItens(List.of(ia));
        var cb = new CobrancaMensal(); cb.setCliente(b); var ib = new ItemCobranca(); ib.setCobranca(cb); ib.setTipo(TipoLancamentoCobranca.MENSALIDADE); ib.setStatus(StatusItemCobranca.PENDENTE); ib.setValorOriginal(new BigDecimal("270")); cb.setItens(List.of(ib));
        when(funcionarios.findById(1L)).thenReturn(Optional.of(colaborador));
        when(piscinas.findByResponsavelId(1L)).thenReturn(List.of(pa,pb));
        when(piscinas.findByClienteIdOrderByNome(1L)).thenReturn(List.of(pa));
        when(piscinas.findByClienteIdOrderByNome(2L)).thenReturn(List.of(pb));
        when(cobrancas.findComClienteEItensPorReferencia(anyString())).thenReturn(List.of(ca,cb));
        var controller = new SalarioController(funcionarios,piscinas,mock(ReembolsoColaboradorRepository.class),mock(ValeColaboradorRepository.class),cobrancas);
        var auth = new UsernamePasswordAuthenticationToken("gestor", "", List.of(new SimpleGrantedAuthority("ROLE_GESTOR")));
        var linhas = controller.listarPiscinasDaComissao(1L, YearMonth.now().toString(), auth);
        assertEquals(2, linhas.size());
        assertEquals(new BigDecimal("270"), linhas.stream().filter(l -> l.get("cliente").equals("Jorge")).findFirst().orElseThrow().get("valor"));
    }
}
