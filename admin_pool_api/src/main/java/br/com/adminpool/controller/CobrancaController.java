package br.com.adminpool.controller;

import br.com.adminpool.dto.BaixaCobrancaRequest;
import br.com.adminpool.dto.EditarValorCobrancaRequest;
import br.com.adminpool.dto.BaixaClientesRequest;
import br.com.adminpool.dto.BaixaItensRequest;
import br.com.adminpool.dto.ResumoCobrancaCliente;
import br.com.adminpool.dto.ResumoVisaoGeral;
import br.com.adminpool.dto.FluxoCaixaEntrada;
import br.com.adminpool.dto.LinhaRelatorioPdf;
import br.com.adminpool.dto.LinhaHistoricoCobranca;
import br.com.adminpool.model.CobrancaMensal;
import br.com.adminpool.model.ItemCobranca;
import br.com.adminpool.repository.ClienteRepository;
import br.com.adminpool.repository.OrdemServicoRepository;
import br.com.adminpool.repository.PedidoProdutoRepository;
import br.com.adminpool.repository.CloroEmergencialRepository;
import br.com.adminpool.service.CobrancaService;
import br.com.adminpool.service.OrdemServicoService;
import br.com.adminpool.service.PedidoProdutoService;
import br.com.adminpool.service.RelatorioPdfService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
@RequestMapping("/api/cobrancas")
public class CobrancaController {

    private static final Logger log = LoggerFactory.getLogger(CobrancaController.class);

    private final CobrancaService cobrancaService;
    private final RelatorioPdfService relatorios;
    private final ClienteRepository clientes;
    private final PedidoProdutoRepository pedidos;
    private final OrdemServicoRepository ordens;
    private final PedidoProdutoService pedidosService;
    private final OrdemServicoService ordensService;
    private final CloroEmergencialRepository cloros;

    public CobrancaController(CobrancaService cobrancaService, RelatorioPdfService relatorios,
                              ClienteRepository clientes, PedidoProdutoRepository pedidos,
                              OrdemServicoRepository ordens, PedidoProdutoService pedidosService,
                              OrdemServicoService ordensService, CloroEmergencialRepository cloros) {
        this.cobrancaService = cobrancaService;
        this.relatorios = relatorios;
        this.clientes = clientes;
        this.pedidos = pedidos;
        this.ordens = ordens;
        this.pedidosService = pedidosService;
        this.ordensService = ordensService;
        this.cloros = cloros;
    }

    @GetMapping
    public List<CobrancaMensal> listar(@RequestParam(required = false) String referencia) {
        long inicio = System.nanoTime();
        List<CobrancaMensal> resultado = referencia == null || referencia.isBlank()
                ? cobrancaService.listarMesAtual()
                : cobrancaService.listarPorReferencia(referencia);
        log.info("GET /api/cobrancas referencia={} concluído em {} ms", referencia,
                (System.nanoTime() - inicio) / 1_000_000);
        return resultado;
    }

    @GetMapping("/meses")
    public List<String> listarMeses() {
        cobrancaService.listarMesAtual();
        return cobrancaService.listarReferencias();
    }

    @GetMapping("/clientes")
    public List<ResumoCobrancaCliente> listarClientes() {
        return cobrancaService.listarResumoClientes();
    }

    @GetMapping("/resumo-visao-geral")
    public ResumoVisaoGeral resumirVisaoGeral() {
        return cobrancaService.resumirVisaoGeral();
    }

    @GetMapping(value = "/relatorio.pdf", produces = "application/pdf")
    public ResponseEntity<byte[]> relatorio(@RequestParam(required = false) Long clienteId,
                                             @RequestParam(required = false) String referencia,
                                             @RequestParam(required = false) List<Integer> diaVencimento,
                                             @RequestParam(required = false) java.time.LocalDate inicio,
                                             @RequestParam(required = false) java.time.LocalDate fim) {
        var linhas = cobrancaService.listarReferencias().stream()
                .flatMap(ref -> cobrancaService.listarPorReferencia(ref).stream())
                .filter(c -> clienteId == null || c.getCliente().getId().equals(clienteId))
                .filter(c -> referencia == null || referencia.isBlank() || c.getReferencia().equals(referencia))
                .filter(c -> diaVencimento == null || diaVencimento.isEmpty()
                        || diaVencimento.contains(c.getVencimento().getDayOfMonth()))
                .filter(c -> inicio == null || !c.getVencimento().isBefore(inicio))
                .filter(c -> fim == null || !c.getVencimento().isAfter(fim))
                .map(c -> new LinhaRelatorioPdf(c.getCliente().getNome(), "Cobrança " + c.getReferencia(), c.getVencimento().toString(), c.getTotal())).toList();
        return ResponseEntity.ok().header("Content-Disposition", "attachment; filename=relatorio-cobrancas.pdf")
                .body(relatorios.gerar("Relatório de cobranças", "Filtros aplicados na tela", linhas));
    }

    @GetMapping("/fluxo-caixa")
    public BigDecimal fluxoCaixa() {
        return cobrancaService.fluxoCaixaMesAtual();
    }

    @GetMapping("/fluxo-caixa/entradas")
    public List<FluxoCaixaEntrada> entradasFluxoCaixa(@RequestParam(required = false) String referencia) {
        return cobrancaService.listarFluxoCaixa(referencia == null || referencia.isBlank()
                ? YearMonth.now() : YearMonth.parse(referencia));
    }

    @GetMapping("/fluxo-caixa/meses")
    public List<String> mesesFluxoCaixa() {
        return cobrancaService.referenciasFluxoCaixa();
    }

    @GetMapping("/clientes/{clienteId}/itens")
    public List<LinhaHistoricoCobranca> listarItens(@PathVariable Long clienteId,
                                                    @RequestParam(defaultValue = "true") boolean pendentes,
                                                    @RequestParam(defaultValue = "true") boolean pagos) {
        return cobrancaService.listarHistoricoCliente(clienteId, pendentes, pagos);
    }

    @GetMapping(value = "/clientes/{clienteId}/historico.pdf", produces = "application/pdf")
    public ResponseEntity<byte[]> historicoClientePdf(@PathVariable Long clienteId,
                                                       @RequestParam(defaultValue = "true") boolean pendentes,
                                                       @RequestParam(defaultValue = "true") boolean pagos,
                                                       @RequestParam(required = false) List<Long> itemIds) {
        var cliente = clientes.findById(clienteId).orElseThrow();
        var linhas = cobrancaService.listarHistoricoCliente(clienteId, pendentes, pagos).stream()
                .filter(item -> itemIds == null || (!item.registroPagamento() && itemIds.contains(item.id())))
                .map(item -> new LinhaRelatorioPdf(cliente.getNome(),
                        descricaoDoHistorico(item), item.data().toString(),
                        item.registroPagamento() ? item.valorPago()
                                : item.status().equals("PAGO") ? item.valorPago() : item.saldoPendente()))
                .toList();
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=historico-" + clienteId + ".pdf")
                .body(relatorios.gerar("Histórico de cobranças - " + cliente.getNome(),
                        itemIds == null ? descricaoFiltrosHistorico(pendentes, pagos) : "Itens selecionados", linhas));
    }

    /** Identifica no PDF se o pedido cobrado era uma capa ou um produto comum. */
    private String descricaoDoHistorico(LinhaHistoricoCobranca item) {
        String descricao = item.descricao();
        if (item.tipo() == br.com.adminpool.model.TipoLancamentoCobranca.CLORO_EMERGENCIAL
                && item.origemId() != null) {
            return cloros.findById(item.origemId()).map(lista -> {
                String usos = lista.getUsos().stream()
                        .map(uso -> uso.getDataUso().format(DateTimeFormatter.ofPattern("dd/MM/uuuu"))
                                + " - " + uso.getQuantidadeKg().stripTrailingZeros().toPlainString() + " kg"
                                + (uso.getDescricao() == null || uso.getDescricao().isBlank()
                                ? "" : " - " + uso.getDescricao()))
                        .collect(java.util.stream.Collectors.joining("\n- "));
                return "Cloro emergencial"
                        + (usos.isBlank() ? "" : "\n- " + usos);
            }).orElse(descricao);
        }
        if (descricao == null || !descricao.startsWith("Pedido #")) return descricao;
        try {
            String codigoTexto = descricao.substring("Pedido #".length()).trim().split("\\s+")[0];
            Long codigo = Long.valueOf(codigoTexto);
            var itensDoPedido = pedidos.findByCodigoPedidoOrderByIdAsc(codigo);
            if (itensDoPedido.isEmpty()) return descricao;
            boolean capa = "CAPA".equals(itensDoPedido.get(0).getTipoPedido());
            String itens = itensDoPedido.stream()
                    .map(pedido -> capa
                            ? pedido.getDescricaoCapa()
                            : pedido.getProduto().getNome() + " - " + pedido.getQuantidade() + " un.")
                    .collect(java.util.stream.Collectors.joining("\n- "));
            return "Pedido #" + codigo + " - " + (capa ? "Capa" : "Produto")
                    + "\n- " + itens;
        } catch (NumberFormatException excecao) {
            return descricao;
        }
    }

    private String descricaoFiltrosHistorico(boolean pendentes, boolean pagos) {
        if (pendentes && pagos) return "Lançamentos pendentes e pagos";
        if (pendentes) return "Somente lançamentos pendentes";
        if (pagos) return "Somente lançamentos pagos";
        return "Nenhum tipo de lançamento selecionado";
    }

    @GetMapping("/itens/{itemId}")
    public ItemCobranca detalharItem(@PathVariable Long itemId) {
        return cobrancaService.detalharItem(itemId);
    }

    @PutMapping("/itens/{itemId}/valor")
    public ItemCobranca editarValorMensalidade(@PathVariable Long itemId,
                                               @RequestBody EditarValorCobrancaRequest requisicao) {
        return cobrancaService.editarValorMensalidade(itemId, requisicao.valor(), requisicao.observacao());
    }

    @DeleteMapping("/itens/{itemId}/mensalidade")
    public ResponseEntity<Void> excluirMensalidade(@PathVariable Long itemId) {
        cobrancaService.excluirMensalidadePendente(itemId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Pedido e OS não devem deixar cobranças órfãs. Assim, excluir pela tela de
     * cobranças remove a origem e todos os lançamentos pendentes dela juntos.
     */
    @jakarta.transaction.Transactional
    @DeleteMapping({"/itens/{itemId}/origem", "/itens/{itemId}/pedido", "/itens/{itemId}/pedido-excluido"})
    public ResponseEntity<Void> excluirOrigemECobranca(@PathVariable Long itemId) {
        ItemCobranca item = cobrancaService.detalharItem(itemId);
        if (item.getTipo() == br.com.adminpool.model.TipoLancamentoCobranca.PEDIDO) {
            Long codigoPedido = cobrancaService.codigoPedidoDaCobranca(itemId);
            if (codigoPedido == null || pedidos.findByCodigoPedidoOrderByIdAsc(codigoPedido).isEmpty()) {
                // Mantém a limpeza possível para cobranças antigas cuja origem já foi apagada.
                cobrancaService.excluirCobrancaDeOrigem(itemId);
            } else {
                pedidosService.excluir(codigoPedido);
            }
        } else if (item.getTipo() == br.com.adminpool.model.TipoLancamentoCobranca.ORDEM_SERVICO) {
            if (item.getOrigemId() == null || !ordens.existsById(item.getOrigemId())) {
                cobrancaService.excluirCobrancaDeOrigem(itemId);
            } else {
                ordensService.excluir(item.getOrigemId());
            }
        } else {
            cobrancaService.excluirItem(itemId);
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/gerar-mes-atual")
    public List<CobrancaMensal> gerarMesAtual() {
        return cobrancaService.gerarMesAtual();
    }

    @PutMapping("/itens/{itemId}/baixar")
    public ResponseEntity<Void> baixarItem(@PathVariable Long itemId,
                                           @RequestBody(required = false) BaixaCobrancaRequest requisicao) {
        cobrancaService.baixarItem(itemId, requisicao == null ? null : requisicao.valor(),
                requisicao == null ? null : requisicao.formaPagamento());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/itens/{itemId}/estornar-baixa")
    public ResponseEntity<Void> estornarBaixa(@PathVariable Long itemId) {
        cobrancaService.estornarBaixaItem(itemId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/itens/baixar")
    public ResponseEntity<Void> baixarItens(@RequestBody BaixaItensRequest requisicao) {
        cobrancaService.baixarItens(requisicao.itemIds(), requisicao.formaPagamento());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/clientes/{clienteId}/baixar-total")
    public ResponseEntity<Void> baixarTotal(@PathVariable Long clienteId,
                                            @RequestBody(required = false) BaixaCobrancaRequest requisicao) {
        cobrancaService.baixarTotalCliente(clienteId, requisicao == null ? null : requisicao.formaPagamento());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/clientes/baixar-total")
    public ResponseEntity<Void> baixarTotaisClientes(@RequestBody BaixaClientesRequest requisicao) {
        cobrancaService.baixarTotaisClientes(requisicao.clienteIds(), requisicao.formaPagamento());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/clientes/{clienteId}/baixar-parcial")
    public ResponseEntity<Void> baixarParcial(@PathVariable Long clienteId,
                                              @RequestBody BaixaCobrancaRequest requisicao) {
        cobrancaService.baixarParcialCliente(clienteId, requisicao.valor(), requisicao.formaPagamento());
        return ResponseEntity.noContent().build();
    }
}
