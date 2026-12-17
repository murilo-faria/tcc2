package br.com.adminpool.service;

import br.com.adminpool.dto.ResumoCobrancaCliente;
import br.com.adminpool.dto.ResumoVisaoGeral;
import br.com.adminpool.dto.FluxoCaixaEntrada;
import br.com.adminpool.dto.LinhaHistoricoCobranca;
import br.com.adminpool.model.BaixaItemCobranca;
import br.com.adminpool.model.Cliente;
import br.com.adminpool.model.CobrancaMensal;
import br.com.adminpool.model.ItemCobranca;
import br.com.adminpool.model.Funcionario;
import br.com.adminpool.model.StatusCobranca;
import br.com.adminpool.model.StatusItemCobranca;
import br.com.adminpool.model.TipoLancamentoCobranca;
import br.com.adminpool.repository.BaixaItemCobrancaRepository;
import br.com.adminpool.repository.ClienteRepository;
import br.com.adminpool.repository.CobrancaRepository;
import br.com.adminpool.repository.ItemCobrancaRepository;
import br.com.adminpool.repository.OrdemServicoRepository;
import br.com.adminpool.repository.PedidoProdutoRepository;
import br.com.adminpool.repository.PiscinaRepository;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;

@Service
public class CobrancaService {

    private static final Logger log = LoggerFactory.getLogger(CobrancaService.class);

    private static final List<StatusItemCobranca> STATUS_EM_ABERTO =
            List.of(StatusItemCobranca.PENDENTE, StatusItemCobranca.PARCIAL);

    private final CobrancaRepository cobrancas;
    private final ClienteRepository clientes;
    private final ItemCobrancaRepository itens;
    private final BaixaItemCobrancaRepository baixas;
    private final PiscinaRepository piscinas;
    private final PedidoProdutoRepository pedidos;
    private final OrdemServicoRepository ordensServico;

    @Autowired
    public CobrancaService(CobrancaRepository cobrancas, ClienteRepository clientes,
                           ItemCobrancaRepository itens, BaixaItemCobrancaRepository baixas,
                           PiscinaRepository piscinas, PedidoProdutoRepository pedidos,
                           OrdemServicoRepository ordensServico) {
        this.cobrancas = cobrancas;
        this.clientes = clientes;
        this.itens = itens;
        this.baixas = baixas;
        this.piscinas = piscinas;
        this.pedidos = pedidos;
        this.ordensServico = ordensServico;
    }

    /** Mantido para os testes unitários já existentes. */
    public CobrancaService(CobrancaRepository cobrancas, ClienteRepository clientes,
                    ItemCobrancaRepository itens, BaixaItemCobrancaRepository baixas,
                    PiscinaRepository piscinas, PedidoProdutoRepository pedidos) {
        this(cobrancas, clientes, itens, baixas, piscinas, pedidos, null);
    }

    public List<CobrancaMensal> listarPorVencimento() {
        atualizarAtrasos();
        return cobrancas.findAllByOrderByVencimentoAsc();
    }

    public List<CobrancaMensal> listarMesAtual() {
        YearMonth mesAtual = YearMonth.now();
        atualizarAtrasos();
        return cobrancas.findMesAtualComAtrasos(mesAtual.toString(), mesAtual.atDay(1));
    }

    /**
     * Mantém a geração e os atrasos atualizados como a lista mensal, mas retorna
     * apenas os três números necessários para a visão geral.
     */
    public ResumoVisaoGeral resumirVisaoGeral() {
        YearMonth mesAtual = YearMonth.now();
        atualizarAtrasos();
        Object[] resumo = cobrancas.resumirPendenciasDoMes(mesAtual.toString(), StatusCobranca.PAGO);
        long quantidade = ((Number) resumo[0]).longValue();
        BigDecimal faturamento = resumo[1] == null ? BigDecimal.ZERO
                : new BigDecimal(resumo[1].toString());
        return new ResumoVisaoGeral(clientes.countByAtivoTrue(), quantidade, faturamento);
    }

    public List<CobrancaMensal> listarPorReferencia(String referencia) {
        long inicio = System.nanoTime();
        YearMonth mes = YearMonth.parse(referencia);
        long inicioGeracao = System.nanoTime();
        if (mes.equals(YearMonth.now())) {
            gerarMes(mes);
        }
        long aposGeracao = System.nanoTime();
        atualizarAtrasos();
        long aposAtrasos = System.nanoTime();
        List<CobrancaMensal> resultado = cobrancas.findComClienteEItensPorReferencia(mes.toString());
        log.info("Desempenho cobranças [{}]: gerar={} ms, atrasos={} ms, busca={} ms, total={} ms, registros={}",
                referencia, milissegundos(inicioGeracao, aposGeracao), milissegundos(aposGeracao, aposAtrasos),
                milissegundos(aposAtrasos, System.nanoTime()), milissegundos(inicio, System.nanoTime()), resultado.size());
        return resultado;
    }

    public List<String> listarReferencias() {
        return cobrancas.findAllByOrderByReferenciaDescVencimentoAsc().stream()
                .map(CobrancaMensal::getReferencia)
                .distinct()
                .toList();
    }

    @Transactional
    public List<ItemCobranca> listarItensCliente(Long clienteId) {
        limparCobrancasOrfasDeOrdemServico();
        limparLancamentosDePedidosExcluidos();
        atualizarAtrasos();
        return itens.findByCobrancaClienteIdOrderByCobrancaReferenciaAscDataLancamentoAscIdAsc(clienteId);
    }

    /**
     * Garante que uma cobrança de pedido nunca fique visível quando o pedido de
     * origem já foi apagado. Também corrige lançamentos pendentes criados antes
     * de a exclusão do pedido passar a removê-los imediatamente.
     */
    private void limparLancamentosDePedidosExcluidos() {
        itens.findByTipo(TipoLancamentoCobranca.PEDIDO).stream()
                .filter(item -> codigoDoPedido(item) != null)
                .filter(item -> pedidos.findByCodigoPedidoOrderByIdAsc(codigoDoPedido(item)).isEmpty())
                .filter(item -> item.getValorPago() == null || item.getValorPago().compareTo(BigDecimal.ZERO) == 0)
                .toList()
                .forEach(this::removerLancamento);
    }

    public List<ItemCobranca> listarItensCliente(Long clienteId, boolean pendentes, boolean pagos) {
        return listarItensCliente(clienteId).stream()
                .filter(item -> (pendentes && STATUS_EM_ABERTO.contains(item.getStatus()))
                        || (pagos && item.getStatus() == StatusItemCobranca.PAGO))
                .toList();
    }

    public List<LinhaHistoricoCobranca> listarHistoricoCliente(Long clienteId, boolean pendentes, boolean pagos) {
        List<ItemCobranca> itensCliente = listarItensCliente(clienteId);
        List<BaixaItemCobranca> baixasCliente = baixas
                .findByItem_Cobranca_Cliente_IdOrderByDataPagamentoDesc(clienteId);
        Map<String, List<BaixaItemCobranca>> porGrupo = baixasCliente.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        baixa -> baixa.getGrupoPagamento() == null ? "baixa-" + baixa.getId() : baixa.getGrupoPagamento(),
                        LinkedHashMap::new, java.util.stream.Collectors.toList()));
        Set<String> gruposParciais = porGrupo.entrySet().stream()
                .filter(entry -> pagamentoFoiParcial(entry, baixasCliente))
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toSet());
        Set<Long> itensDeAbatesParciais = porGrupo.entrySet().stream()
                .filter(entry -> gruposParciais.contains(entry.getKey()))
                .flatMap(entry -> entry.getValue().stream())
                .map(baixa -> baixa.getItem().getId()).collect(java.util.stream.Collectors.toSet());
        List<LinhaHistoricoCobranca> resultado = new ArrayList<>();
        if (pendentes) {
            itensCliente.stream().filter(item -> STATUS_EM_ABERTO.contains(item.getStatus()))
                    .map(this::linhaDoItem).forEach(resultado::add);
        }
        if (pagos) {
            itensCliente.stream()
                    .filter(item -> item.getStatus() == StatusItemCobranca.PAGO)
                    .filter(item -> !itensDeAbatesParciais.contains(item.getId()))
                    .map(this::linhaDoItem).forEach(resultado::add);
            porGrupo.entrySet().stream().filter(entry -> gruposParciais.contains(entry.getKey()))
                    .map(entry -> linhaDoPagamento(entry, true)).forEach(resultado::add);
        }
        return resultado.stream().sorted(Comparator
                .comparing(LinhaHistoricoCobranca::data, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(LinhaHistoricoCobranca::id, Comparator.reverseOrder())).toList();
    }

    public ItemCobranca detalharItem(Long itemId) {
        return itens.findById(itemId).orElseThrow();
    }

    public List<ItemCobranca> listarItensPendentesCliente(Long clienteId) {
        atualizarAtrasos();
        return itens.findByCobrancaClienteIdAndStatusInOrderByCobrancaReferenciaAscDataLancamentoAscIdAsc(
                clienteId, STATUS_EM_ABERTO);
    }

    @Transactional
    public List<ResumoCobrancaCliente> listarResumoClientes() {
        limparCobrancasOrfasDeOrdemServico();
        atualizarAtrasos();
        // Clientes inativos continuam aparecendo caso ainda tenham débitos antigos.
        return clientes.findAll().stream().map(cliente -> {
            List<ItemCobranca> pendentes = itens
                    .findByCobrancaClienteIdAndStatusInOrderByCobrancaReferenciaAscDataLancamentoAscIdAsc(
                            cliente.getId(), STATUS_EM_ABERTO);
            BigDecimal total = pendentes.stream().map(ItemCobranca::getSaldoPendente)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            boolean atrasado = pendentes.stream().anyMatch(item -> item.getVencimento().isBefore(LocalDate.now()));
            return new ResumoCobrancaCliente(cliente.getId(), cliente.getNome(), total, pendentes.size(), atrasado);
        }).sorted(Comparator
                .comparingInt((ResumoCobrancaCliente resumo) -> resumo.possuiAtraso() ? 0
                        : resumo.totalPendente().compareTo(BigDecimal.ZERO) > 0 ? 1 : 2)
                .thenComparing(ResumoCobrancaCliente::clienteNome, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public BigDecimal fluxoCaixaMesAtual() {
        return listarFluxoCaixa(YearMonth.now()).stream()
                .map(FluxoCaixaEntrada::valor).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public List<FluxoCaixaEntrada> listarFluxoCaixa(YearMonth mes) {
        return baixas.findByDataPagamentoBetween(mes.atDay(1).atStartOfDay(), mes.atEndOfMonth().atTime(LocalTime.MAX))
                .stream()
                .sorted(Comparator.comparing(BaixaItemCobranca::getDataPagamento).reversed())
                .map(baixa -> new FluxoCaixaEntrada(baixa.getId(), baixa.getItem().getCobranca().getCliente().getNome(),
                        baixa.getItem().getDescricao(), baixa.getValor(), baixa.getFormaPagamento(), baixa.getDataPagamento(),
                        baixa.getItem().getReferencia()))
                .toList();
    }

    public List<String> referenciasFluxoCaixa() {
        return baixas.findAllByOrderByDataPagamentoDesc().stream()
                .map(baixa -> YearMonth.from(baixa.getDataPagamento()).toString())
                .distinct().toList();
    }

    /** Gera o próximo mês à meia-noite do último dia do mês vigente. */
    @Scheduled(cron = "0 0 0 L * *", zone = "America/Sao_Paulo")
    public void gerarCobrancasNoUltimoDiaDoMes() {
        gerarMes(YearMonth.now(ZoneId.of("America/Sao_Paulo")).plusMonths(1));
    }

    @Transactional
    public CobrancaMensal gerar(Cliente cliente, YearMonth mes) {
        return cobrancas.findByClienteIdAndReferencia(cliente.getId(), mes.toString())
                .orElseGet(() -> criarCobranca(cliente, mes));
    }

    /** Impede duplicidade, mas permite recuperar uma mensalidade cancelada sem pagamentos. */
    public void validarReativacao(Cliente cliente, LocalDate vencimento) {
        YearMonth mes = YearMonth.from(vencimento);
        cobrancas.findByClienteIdAndReferencia(cliente.getId(), mes.toString()).ifPresent(cobranca -> {
            var mensalidades = itens.findByCobrancaIdAndTipo(cobranca.getId(), TipoLancamentoCobranca.MENSALIDADE);
            boolean bloqueada = mensalidades.stream().anyMatch(item ->
                    item.getStatus() != StatusItemCobranca.CANCELADO
                    || (item.getValorPago() != null && item.getValorPago().signum() > 0)
                    || !baixas.findByItemIdOrderByDataPagamentoDesc(item.getId()).isEmpty());
            if (mensalidades.size() > 1 || bloqueada) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT,
                        "Já existe mensalidade neste mês. Confira o histórico antes de reativar.");
            }
            if (!vencimento.equals(cobranca.getVencimento()) && cobranca.getItens().stream()
                    .anyMatch(item -> item.getTipo() != TipoLancamentoCobranca.MENSALIDADE)) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.CONFLICT,
                        "Já existem outros lançamentos neste mês com outro vencimento. Confira a cobrança.");
            }
        });
    }

    public void gerarMensalidadeNaReativacao(Cliente cliente, LocalDate vencimento) {
        YearMonth mes = YearMonth.from(vencimento);
        if (mes.equals(YearMonth.now(ZoneId.of("America/Sao_Paulo")))) {
            CobrancaMensal cobranca = gerar(cliente, mes);
            cobranca.setVencimento(vencimento);
            cobrancas.save(cobranca);
            var mensalidades = itens.findByCobrancaIdAndTipo(cobranca.getId(), TipoLancamentoCobranca.MENSALIDADE);
            if (mensalidades.isEmpty()) {
                itens.save(novaMensalidade(cobranca, cliente, valorMensalidadeDasPiscinas(cliente)));
            } else {
                ItemCobranca anterior = mensalidades.getFirst();
                ItemCobranca nova = novaMensalidade(cobranca, cliente, valorMensalidadeDasPiscinas(cliente));
                anterior.setResponsavelReferencia(nova.getResponsavelReferencia());
                anterior.setValorOriginal(nova.getValorOriginal());
                anterior.setValorPago(BigDecimal.ZERO);
                anterior.setDataLancamento(vencimento);
                anterior.setDataUltimoPagamento(null);
                anterior.setObservacao(null);
                anterior.setStatus(StatusItemCobranca.PENDENTE);
                itens.save(anterior);
            }
            recalcular(cobranca);
        }
    }

    @Transactional
    public List<CobrancaMensal> gerarMesAtual() {
        return gerarMes(YearMonth.now());
    }

    @Transactional
    public List<CobrancaMensal> gerarMes(YearMonth mes) {
        List<Cliente> clientesElegiveis = clientes.findAll().stream()
                .filter(cliente -> deveGerarMensalidade(cliente, mes)).toList();
        Map<Long, CobrancaMensal> cobrancasPorCliente = cobrancas.findComClienteEItensPorReferencia(mes.toString())
                .stream().collect(java.util.stream.Collectors.toMap(c -> c.getCliente().getId(), c -> c));

        for (Cliente cliente : clientesElegiveis) {
            cobrancasPorCliente.computeIfAbsent(cliente.getId(), id -> criarCobranca(cliente, mes));
        }
        sincronizarMensalidadesDoMes(clientesElegiveis, cobrancasPorCliente, mes);
        return new ArrayList<>(cobrancasPorCliente.values());
    }

    /**
     * Antes de mover uma piscina ou inativar o cliente, preserva quem era o
     * responsável pela mensalidade já aberta no mês atual.
     */
    @Transactional
    public void congelarResponsavelDaMensalidadeAtual(Cliente cliente, Funcionario responsavelAtual) {
        CobrancaMensal cobranca = cobrancas.findByClienteIdAndReferencia(
                cliente.getId(), YearMonth.now().toString()).orElse(null);
        if (cobranca == null) return;
        Funcionario responsavel = responsavelAtual;
        if (responsavel == null) {
            var responsaveis = piscinas.findByClienteIdOrderByNome(cliente.getId()).stream()
                    .map(piscina -> piscina.getResponsavel())
                    .filter(java.util.Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            if (responsaveis.size() == 1) responsavel = responsaveis.iterator().next();
        }
        if (responsavel == null) return;
        Funcionario responsavelDaReferencia = responsavel;
        itens.findByCobrancaIdAndTipo(cobranca.getId(), TipoLancamentoCobranca.MENSALIDADE).stream()
                .filter(item -> item.getResponsavelReferencia() == null)
                .forEach(item -> item.setResponsavelReferencia(responsavelDaReferencia));
    }

    @Transactional
    public ItemCobranca adicionarLancamento(Long clienteId, TipoLancamentoCobranca tipo,
                                             Long origemId, String descricao, BigDecimal valor) {
        if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("O valor do lançamento deve ser maior que zero.");
        }
        if (origemId != null && itens.existsByTipoAndOrigemId(tipo, origemId)) {
            throw new IllegalStateException("Este lançamento já foi incluído na cobrança.");
        }
        Cliente cliente = clientes.findById(clienteId).orElseThrow();
        YearMonth referencia = referenciaParaNovoLancamento(cliente);
        CobrancaMensal cobranca = gerar(cliente, referencia);

        ItemCobranca item = new ItemCobranca();
        item.setCobranca(cobranca);
        item.setTipo(tipo);
        item.setOrigemId(origemId);
        item.setDescricao(descricao);
        item.setDataLancamento(LocalDate.now());
        item.setValorOriginal(valor);
        item.setValorPago(BigDecimal.ZERO);
        item.setStatus(StatusItemCobranca.PENDENTE);
        ItemCobranca salvo = itens.save(item);
        recalcular(cobranca);
        return salvo;
    }

    @Transactional
    public List<ItemCobranca> adicionarLancamentosParcelados(Long clienteId, TipoLancamentoCobranca tipo,
                                                               Long origemId, String descricao, BigDecimal valor,
                                                               int parcelas) {
        if (parcelas == 1) {
            return List.of(adicionarLancamento(clienteId, tipo, origemId, descricao, valor));
        }
        if (parcelas != 2) {
            throw new IllegalArgumentException("O pedido pode ser dividido em uma ou duas parcelas.");
        }
        if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("O valor do lançamento deve ser maior que zero.");
        }
        if (origemId != null && itens.existsByTipoAndOrigemId(tipo, origemId)) {
            throw new IllegalStateException("Este lançamento já foi incluído na cobrança.");
        }
        Cliente cliente = clientes.findById(clienteId).orElseThrow();
        YearMonth primeiraReferencia = referenciaParaNovoLancamento(cliente);
        BigDecimal primeiraParcela = valor.divide(BigDecimal.valueOf(2), 2, java.math.RoundingMode.HALF_UP);
        BigDecimal segundaParcela = valor.subtract(primeiraParcela);
        List<ItemCobranca> resultado = new ArrayList<>();
        for (int numero = 1; numero <= 2; numero++) {
            CobrancaMensal cobranca = gerar(cliente, primeiraReferencia.plusMonths(numero - 1));
            ItemCobranca item = new ItemCobranca();
            item.setCobranca(cobranca);
            item.setTipo(tipo);
            item.setOrigemId(origemId);
            item.setDescricao(descricao + " — Parcela " + numero + "/2");
            item.setDataLancamento(LocalDate.now());
            item.setValorOriginal(numero == 1 ? primeiraParcela : segundaParcela);
            item.setValorPago(BigDecimal.ZERO);
            item.setStatus(StatusItemCobranca.PENDENTE);
            resultado.add(itens.save(item));
            recalcular(cobranca);
        }
        return resultado;
    }

    @Transactional
    public void removerLancamento(TipoLancamentoCobranca tipo, Long origemId) {
        List<ItemCobranca> lancamentos = itens.findAllByTipoAndOrigemId(tipo, origemId);
        if (lancamentos.isEmpty()) throw new IllegalArgumentException("Lançamento de cobrança não encontrado.");
        removerLancamentos(lancamentos);
    }

    /** Remove o lançamento quando ele existir; usada ao apagar uma origem ainda aberta. */
    @Transactional
    public void removerLancamentoSeExistir(TipoLancamentoCobranca tipo, Long origemId) {
        removerLancamentosEmCascata(itens.findAllByTipoAndOrigemId(tipo, origemId));
    }

    /**
     * Remove a cobrança criada por uma OS. Além do vínculo atual por origemId,
     * reconhece lançamentos antigos pelo número exibido na descrição. Assim uma
     * OS excluída nunca deixa uma cobrança órfã no cliente.
     */
    @Transactional
    public void removerLancamentosDeOrdemServicoSeExistirem(Long idOrdemServico) {
        removerLancamentosEmCascata(itens.findByTipo(TipoLancamentoCobranca.ORDEM_SERVICO).stream()
                .filter(item -> idOrdemServico.equals(item.getOrigemId())
                        || idOrdemServico.equals(codigoDaOrdemServico(item)))
                .toList());
    }

    /** Limpa cobranças legadas cuja OS já foi excluída do sistema. */
    private void limparCobrancasOrfasDeOrdemServico() {
        if (ordensServico == null) return;
        List<ItemCobranca> orfas = itens.findByTipo(TipoLancamentoCobranca.ORDEM_SERVICO).stream()
                .filter(item -> {
                    Long idOrdem = item.getOrigemId() != null
                            ? item.getOrigemId() : codigoDaOrdemServico(item);
                    return idOrdem != null && !ordensServico.existsById(idOrdem);
                })
                .toList();
        removerLancamentosEmCascata(orfas);
    }

    /**
     * Remove os lançamentos pendentes de um pedido. Para pedidos antigos, que
     * foram gravados antes do vínculo de origem existir, o número no texto do
     * lançamento também é usado para localizar o pedido correto.
     */
    @Transactional
    public void removerLancamentosDePedidoSeExistirem(Long codigoPedido) {
        removerLancamentosEmCascata(itens.findByTipo(TipoLancamentoCobranca.PEDIDO).stream()
                .filter(item -> codigoPedido.equals(codigoDoPedido(item)))
                .toList());
    }

    /** Permite ao gestor remover uma cobrança pendente de pedido ou OS. */
    @Transactional
    public void excluirCobrancaDeOrigem(Long itemId) {
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        if (item.getTipo() != TipoLancamentoCobranca.PEDIDO
                && item.getTipo() != TipoLancamentoCobranca.ORDEM_SERVICO) {
            throw new IllegalArgumentException("Somente cobranças de pedido ou OS podem ser excluídas aqui.");
        }
        if (item.getTipo() == TipoLancamentoCobranca.PEDIDO) {
            Long codigoPedido = codigoDoPedido(item);
            if (codigoPedido == null) throw new IllegalArgumentException("Cobrança de pedido sem identificação.");
            removerLancamentosEmCascata(itens.findByTipo(TipoLancamentoCobranca.PEDIDO).stream()
                    .filter(lancamento -> codigoPedido.equals(codigoDoPedido(lancamento)))
                    .toList());
            return;
        }
        if (item.getOrigemId() == null) {
            removerLancamentosEmCascata(List.of(item));
            return;
        }
        removerLancamentosEmCascata(itens.findAllByTipoAndOrigemId(TipoLancamentoCobranca.ORDEM_SERVICO,
                item.getOrigemId()));
    }

    /** Altera somente uma mensalidade ainda pendente; não muda as mensalidades futuras. */
    @Transactional
    public ItemCobranca editarValorMensalidade(Long itemId, BigDecimal valor, String observacao) {
        if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Informe um valor maior que zero.");
        }
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        if (item.getTipo() != TipoLancamentoCobranca.MENSALIDADE) {
            throw new IllegalArgumentException("Somente mensalidades podem ter o valor alterado aqui.");
        }
        if (item.getValorPago() != null && item.getValorPago().compareTo(BigDecimal.ZERO) > 0) {
            throw new IllegalStateException("Não é possível alterar uma mensalidade que já recebeu pagamento.");
        }
        item.setValorOriginal(valor);
        item.setStatus(StatusItemCobranca.PENDENTE);
        item.marcarValorAjustado(observacao);
        ItemCobranca salvo = itens.save(item);
        recalcular(item.getCobranca());
        return salvo;
    }

    /** Cancela a mensalidade nesta referência e remove os pagamentos vinculados. */
    @Transactional
    public void excluirMensalidadePendente(Long itemId) {
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        if (item.getTipo() != TipoLancamentoCobranca.MENSALIDADE) {
            throw new IllegalArgumentException("Somente mensalidades podem ser excluídas aqui.");
        }
        itens.findAllByTipoAndOrigemId(TipoLancamentoCobranca.SALDO_ANTERIOR, item.getId())
                .forEach(this::removerLancamentoEmCascata);
        baixas.deleteByItemId(item.getId());
        // A linha cancelada impede a geração automática da mesma mensalidade.
        item.setStatus(StatusItemCobranca.CANCELADO);
        item.setValorPago(BigDecimal.ZERO);
        item.setDataUltimoPagamento(null);
        item.setObservacao("[MENSALIDADE_CANCELADA]");
        itens.saveAndFlush(item);
        recalcular(item.getCobranca());
    }

    @Transactional
    public void excluirItem(Long itemId) {
        ItemCobranca item = detalharItem(itemId);
        if (item.getTipo() == TipoLancamentoCobranca.MENSALIDADE) {
            excluirMensalidadePendente(itemId);
        } else {
            removerLancamentoEmCascata(item);
        }
    }

    /** Retorna o código do pedido inclusive para lançamentos antigos sem vínculo preenchido. */
    public Long codigoPedidoDaCobranca(Long itemId) {
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        if (item.getTipo() != TipoLancamentoCobranca.PEDIDO) {
            throw new IllegalArgumentException("Esta cobrança não pertence a um pedido.");
        }
        return codigoDoPedido(item);
    }

    private Long codigoDoPedido(ItemCobranca item) {
        String descricao = item.getDescricao();
        String prefixo = "Pedido #";
        if (descricao != null && descricao.startsWith(prefixo)) {
            String restante = descricao.substring(prefixo.length()).trim();
            int fim = 0;
            while (fim < restante.length() && Character.isDigit(restante.charAt(fim))) fim++;
            if (fim > 0) {
                try {
                    return Long.valueOf(restante.substring(0, fim));
                } catch (NumberFormatException excecao) {
                    // Usa o vínculo interno abaixo quando o texto for inválido.
                }
            }
        }
        return item.getOrigemId();
    }

    private Long codigoDaOrdemServico(ItemCobranca item) {
        String descricao = item.getDescricao();
        String prefixo = "OS #";
        if (descricao == null || !descricao.startsWith(prefixo)) return null;
        String restante = descricao.substring(prefixo.length()).trim();
        int fim = 0;
        while (fim < restante.length() && Character.isDigit(restante.charAt(fim))) fim++;
        if (fim == 0) return null;
        try {
            return Long.valueOf(restante.substring(0, fim));
        } catch (NumberFormatException excecao) {
            return null;
        }
    }

    private void removerLancamentos(List<ItemCobranca> lancamentos) {
        if (lancamentos.stream().anyMatch(item -> item.getValorPago() != null
                && item.getValorPago().compareTo(BigDecimal.ZERO) > 0)) {
            throw new IllegalStateException("Não é possível desfazer um lançamento que já possui pagamento recebido.");
        }
        lancamentos.forEach(this::removerLancamento);
    }

    /**
     * Exclusão da origem (Pedido ou OS): apaga também as baixas, pois o
     * lançamento inteiro foi criado por uma origem que não existe mais.
     */
    private void removerLancamentosEmCascata(List<ItemCobranca> lancamentos) {
        lancamentos.forEach(this::removerLancamentoEmCascata);
    }

    private void removerLancamentoEmCascata(ItemCobranca item) {
        itens.findAllByTipoAndOrigemId(TipoLancamentoCobranca.SALDO_ANTERIOR, item.getId())
                .forEach(this::removerLancamentoEmCascata);
        CobrancaMensal cobranca = item.getCobranca();
        baixas.deleteByItemId(item.getId());
        cobranca.getItens().removeIf(vinculado -> item.getId().equals(vinculado.getId()));
        itens.delete(item);
        itens.flush();
        recalcular(cobranca);
    }

    private void removerLancamento(ItemCobranca item) {
        if (item.getValorPago() != null && item.getValorPago().compareTo(BigDecimal.ZERO) > 0) {
            throw new IllegalStateException("Não é possível desfazer um lançamento que já possui pagamento recebido.");
        }
        CobrancaMensal cobranca = item.getCobranca();
        cobranca.getItens().removeIf(vinculado -> item.getId().equals(vinculado.getId()));
        itens.delete(item);
        itens.flush();
        recalcular(cobranca);
    }

    @Transactional
    public ItemCobranca baixarItem(Long itemId, BigDecimal valor, String formaPagamento) {
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        BigDecimal saldo = item.getSaldoPendente();
        BigDecimal valorBaixa = valor == null ? saldo : valor;
        validarValorBaixa(valorBaixa, saldo);
        String grupo = valorBaixa.compareTo(saldo) < 0
                ? "PARCIAL:" + UUID.randomUUID()
                : UUID.randomUUID().toString();
        registrarBaixa(item, valorBaixa, formaPagamento, grupo);
        return item;
    }

    @Transactional
    public void estornarBaixaItem(Long itemId) {
        ItemCobranca item = itens.findById(itemId).orElseThrow();
        if (item.getStatus() != StatusItemCobranca.PAGO) {
            throw new IllegalStateException("Somente uma cobrança paga pode ser reaberta.");
        }
        baixas.deleteAll(baixas.findByItemIdOrderByDataPagamentoDesc(itemId));
        item.setValorPago(BigDecimal.ZERO);
        item.setStatus(StatusItemCobranca.PENDENTE);
        item.setDataUltimoPagamento(null);
        itens.save(item);
        recalcular(item.getCobranca());
    }

    @Transactional
    public void baixarItens(List<Long> itemIds, String formaPagamento) {
        if (itemIds == null || itemIds.isEmpty()) {
            throw new IllegalArgumentException("Selecione pelo menos um item.");
        }
        String grupo = UUID.randomUUID().toString();
        for (Long itemId : itemIds) {
            ItemCobranca item = itens.findById(itemId).orElseThrow();
            BigDecimal saldo = item.getSaldoPendente();
            if (saldo.compareTo(BigDecimal.ZERO) > 0) {
                registrarBaixa(item, saldo, formaPagamento, grupo);
            }
        }
    }

    @Transactional
    public void baixarTotalCliente(Long clienteId, String formaPagamento) {
        List<Long> ids = listarItensPendentesCliente(clienteId).stream().map(ItemCobranca::getId).toList();
        if (ids.isEmpty()) {
            throw new IllegalStateException("O cliente não possui valores pendentes.");
        }
        baixarItens(ids, formaPagamento);
    }

    @Transactional
    public void baixarTotaisClientes(List<Long> clienteIds, String formaPagamento) {
        if (clienteIds == null || clienteIds.isEmpty()) {
            throw new IllegalArgumentException("Selecione pelo menos um cliente.");
        }
        List<Long> itemIds = clienteIds.stream()
                .distinct()
                .flatMap(clienteId -> listarItensPendentesCliente(clienteId).stream())
                .map(ItemCobranca::getId)
                .toList();
        if (itemIds.isEmpty()) {
            throw new IllegalStateException("Os clientes selecionados não possuem valores pendentes.");
        }
        baixarItens(itemIds, formaPagamento);
    }

    @Transactional
    public void baixarParcialCliente(Long clienteId, BigDecimal valor, String formaPagamento) {
        List<ItemCobranca> pendentes = listarItensPendentesCliente(clienteId);
        BigDecimal total = pendentes.stream().map(ItemCobranca::getSaldoPendente)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        validarValorBaixa(valor, total);

        BigDecimal restantePagamento = valor;
        String grupo = (valor.compareTo(total) < 0 ? "PARCIAL_CLIENTE:" : "") + UUID.randomUUID();
        for (ItemCobranca item : pendentes) {
            if (restantePagamento.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal aplicado = restantePagamento.min(item.getSaldoPendente());
            registrarBaixa(item, aplicado, formaPagamento, grupo);
            restantePagamento = restantePagamento.subtract(aplicado);
        }
    }

    private CobrancaMensal criarCobranca(Cliente cliente, YearMonth mes) {
        if (cliente.getDiaVencimento() == null) {
            throw new IllegalArgumentException("Cliente sem dia de vencimento.");
        }
        CobrancaMensal cobranca = new CobrancaMensal();
        cobranca.setCliente(cliente);
        cobranca.setReferencia(mes.toString());
        LocalDate primeiroVencimento = cliente.getPrimeiroVencimento();
        if (primeiroVencimento != null && YearMonth.from(primeiroVencimento).equals(mes)) {
            cobranca.setVencimento(primeiroVencimento);
        } else {
            int diaValido = Math.min(cliente.getDiaVencimento(), mes.lengthOfMonth());
            cobranca.setVencimento(mes.atDay(diaValido));
        }
        cobranca.setMensalidade(BigDecimal.ZERO);
        cobranca.setProdutos(BigDecimal.ZERO);
        cobranca.setServicos(BigDecimal.ZERO);
        cobranca.setTotal(BigDecimal.ZERO);
        cobranca.setValorPago(BigDecimal.ZERO);
        return cobrancas.save(cobranca);
    }

    private boolean deveGerarMensalidade(Cliente cliente, YearMonth mes) {
        if (!cliente.isAtivo() || cliente.getDiaVencimento() == null) {
            return false;
        }
        LocalDate primeiro = cliente.getPrimeiroVencimento();
        return primeiro == null || !mes.isBefore(YearMonth.from(primeiro));
    }

    private void garantirMensalidade(CobrancaMensal cobranca, Cliente cliente) {
        List<ItemCobranca> mensalidades = itens.findByCobrancaIdAndTipo(
                cobranca.getId(), TipoLancamentoCobranca.MENSALIDADE);
        if (!mensalidades.isEmpty()) {
            ItemCobranca mensalidade = mensalidades.getFirst();
            // Enquanto estiver totalmente em aberto, a mensalidade acompanha as
            // piscinas atuais do cliente. Cobranças já recebidas não são alteradas.
            if (!mensalidade.isValorAjustado()
                    && mensalidade.getValorPago().compareTo(BigDecimal.ZERO) == 0
                    && STATUS_EM_ABERTO.contains(mensalidade.getStatus())) {
                mensalidade.setValorOriginal(valorMensalidadeDasPiscinas(cliente));
                itens.save(mensalidade);
                recalcular(cobranca);
            }
            return;
        }
        ItemCobranca item = new ItemCobranca();
        item.setCobranca(cobranca);
        item.setTipo(TipoLancamentoCobranca.MENSALIDADE);
        item.setDescricao("Mensalidade " + cobranca.getReferencia());
        item.setDataLancamento(cobranca.getVencimento());
        item.setValorOriginal(valorMensalidadeDasPiscinas(cliente));
        item.setValorPago(BigDecimal.ZERO);
        item.setStatus(StatusItemCobranca.PENDENTE);
        itens.save(item);
        recalcular(cobranca);
    }

    private BigDecimal valorMensalidadeDasPiscinas(Cliente cliente) {
        return piscinas.findByClienteIdOrderByNome(cliente.getId()).stream()
                .map(piscina -> piscina.getValorMensalidade() == null ? BigDecimal.ZERO : piscina.getValorMensalidade())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private YearMonth referenciaParaNovoLancamento(Cliente cliente) {
        YearMonth referencia = YearMonth.now();
        if (cliente.getPrimeiroVencimento() != null) {
            YearMonth primeiroMes = YearMonth.from(cliente.getPrimeiroVencimento());
            if (referencia.isBefore(primeiroMes)) {
                referencia = primeiroMes;
            }
        }
        CobrancaMensal atual = cobrancas.findByClienteIdAndReferencia(cliente.getId(), referencia.toString())
                .orElse(null);
        if (atual != null && atual.getStatus() == StatusCobranca.PAGO) {
            referencia = referencia.plusMonths(1);
        }
        return referencia;
    }

    private void registrarBaixa(ItemCobranca item, BigDecimal valor, String formaPagamento, String grupo) {
        BigDecimal novoValorPago = item.getValorPago().add(valor);
        item.setValorPago(novoValorPago);
        item.setDataUltimoPagamento(LocalDate.now());
        item.setStatus(novoValorPago.compareTo(item.getValorOriginal()) >= 0
                ? StatusItemCobranca.PAGO : StatusItemCobranca.PARCIAL);
        itens.save(item);

        BaixaItemCobranca baixa = new BaixaItemCobranca();
        baixa.setItem(item);
        baixa.setValor(valor);
        baixa.setFormaPagamento(formaPagamento);
        baixa.setGrupoPagamento(grupo);
        baixa.setDataPagamento(LocalDateTime.now());
        baixas.save(baixa);
        recalcular(item.getCobranca());
    }

    /**
     * Mantém a mensalidade ligada ao total das piscinas como antes, mas busca
     * piscinas e itens em lote. Assim a leitura do mês não faz uma consulta por cliente.
     */
    private void sincronizarMensalidadesDoMes(List<Cliente> clientesElegiveis,
                                              Map<Long, CobrancaMensal> cobrancasPorCliente,
                                              YearMonth mes) {
        if (clientesElegiveis.isEmpty()) return;

        List<Long> clienteIds = clientesElegiveis.stream().map(Cliente::getId).toList();
        List<Long> cobrancaIds = cobrancasPorCliente.values().stream().map(CobrancaMensal::getId).toList();
        Map<Long, BigDecimal> valorPorCliente = piscinas.findByClienteIdIn(clienteIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(piscina -> piscina.getCliente().getId(),
                        java.util.stream.Collectors.mapping(piscina -> piscina.getValorMensalidade() == null
                                        ? BigDecimal.ZERO : piscina.getValorMensalidade(),
                                java.util.stream.Collectors.reducing(BigDecimal.ZERO, BigDecimal::add))));
        Map<Long, ItemCobranca> mensalidadePorCobranca = itens
                .findByCobrancaIdInAndTipo(cobrancaIds, TipoLancamentoCobranca.MENSALIDADE).stream()
                .collect(java.util.stream.Collectors.toMap(item -> item.getCobranca().getId(), item -> item));

        List<ItemCobranca> novosOuAlterados = new ArrayList<>();
        List<CobrancaMensal> cobrancasParaRecalcular = new ArrayList<>();
        for (Cliente cliente : clientesElegiveis) {
            CobrancaMensal cobranca = cobrancasPorCliente.get(cliente.getId());
            BigDecimal valorAtual = valorPorCliente.getOrDefault(cliente.getId(), BigDecimal.ZERO);
            ItemCobranca mensalidade = mensalidadePorCobranca.get(cobranca.getId());
            if (mensalidade == null) {
                mensalidade = novaMensalidade(cobranca, cliente, valorAtual);
                novosOuAlterados.add(mensalidade);
                cobrancasParaRecalcular.add(cobranca);
            // Depois que o mês começou, o lançamento vira uma fotografia daquele
            // mês. Alterações no cadastro da piscina passam a valer no próximo.
            } else if (mes.isAfter(YearMonth.now())
                    && !mensalidade.isValorAjustado()
                    && mensalidade.getValorPago().compareTo(BigDecimal.ZERO) == 0
                    && STATUS_EM_ABERTO.contains(mensalidade.getStatus())
                    && mensalidade.getValorOriginal().compareTo(valorAtual) != 0) {
                mensalidade.setValorOriginal(valorAtual);
                novosOuAlterados.add(mensalidade);
                cobrancasParaRecalcular.add(cobranca);
            }
        }
        if (!novosOuAlterados.isEmpty()) itens.saveAll(novosOuAlterados);
        cobrancasParaRecalcular.forEach(this::recalcular);
    }

    private ItemCobranca novaMensalidade(CobrancaMensal cobranca, Cliente cliente, BigDecimal valor) {
        ItemCobranca item = new ItemCobranca();
        item.setCobranca(cobranca);
        item.setTipo(TipoLancamentoCobranca.MENSALIDADE);
        // A folha do mês não pode mudar quando a piscina troca de responsável.
        // Grava o responsável na própria mensalidade no instante do lançamento.
        var responsaveis = piscinas.findByClienteIdOrderByNome(cliente.getId()).stream()
                .map(piscina -> piscina.getResponsavel())
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        if (responsaveis.size() == 1) {
            item.setResponsavelReferencia(responsaveis.iterator().next());
        }
        item.setDescricao("Mensalidade " + cobranca.getReferencia());
        item.setDataLancamento(cobranca.getVencimento());
        item.setValorOriginal(valor);
        item.setValorPago(BigDecimal.ZERO);
        item.setStatus(StatusItemCobranca.PENDENTE);
        return item;
    }

    private LinhaHistoricoCobranca linhaDoItem(ItemCobranca item) {
        // A mensalidade deve sempre aparecer com o dia de vencimento. A data de
        // lançamento pode ser diferente quando a cobrança é gerada antes ou
        // depois desse dia.
        LocalDate dataExibicao = item.getTipo() == TipoLancamentoCobranca.MENSALIDADE
                ? item.getVencimento()
                : item.getDataUltimoPagamento() == null ? item.getDataLancamento() : item.getDataUltimoPagamento();
        return new LinhaHistoricoCobranca(item.getId(), descricaoSemSaldoAnterior(item.getDescricao()),
                item.getReferencia(), item.getVencimento(), dataExibicao,
                item.getSaldoPendente(), item.getValorPago(), item.getStatus().name(), item.isAtrasado(), false,
                item.getTipo(), item.getOrigemId(), item.getDataLancamento(), item.getObservacao());
    }

    private boolean pagamentoFoiParcial(Map.Entry<String, List<BaixaItemCobranca>> grupo,
                                         List<BaixaItemCobranca> historico) {
        if (grupo.getKey().startsWith("PARCIAL_CLIENTE:")) return true;
        for (BaixaItemCobranca baixa : grupo.getValue()) {
            BigDecimal anterior = historico.stream()
                    .filter(outra -> outra.getItem().getId().equals(baixa.getItem().getId()))
                    .filter(outra -> !grupo.getValue().contains(outra))
                    .filter(outra -> outra.getDataPagamento().isBefore(baixa.getDataPagamento())
                            || (outra.getDataPagamento().equals(baixa.getDataPagamento())
                            && outra.getId().compareTo(baixa.getId()) < 0))
                    .map(BaixaItemCobranca::getValor).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal nesteGrupo = grupo.getValue().stream()
                    .filter(outra -> outra.getItem().getId().equals(baixa.getItem().getId()))
                    .map(BaixaItemCobranca::getValor).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (anterior.add(nesteGrupo).compareTo(baixa.getItem().getValorOriginal()) < 0) return true;
        }
        return false;
    }

    private LinhaHistoricoCobranca linhaDoPagamento(Map.Entry<String, List<BaixaItemCobranca>> grupo,
                                                     boolean abateParcial) {
        List<BaixaItemCobranca> baixasDoGrupo = grupo.getValue();
        BaixaItemCobranca primeira = baixasDoGrupo.getFirst();
        BigDecimal valor = baixasDoGrupo.stream().map(BaixaItemCobranca::getValor)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        LocalDate data = baixasDoGrupo.stream().map(BaixaItemCobranca::getDataPagamento)
                .max(Comparator.naturalOrder()).orElseThrow().toLocalDate();
        String descricaoBase = baixasDoGrupo.stream()
                .map(baixa -> descricaoSemSaldoAnterior(baixa.getItem().getDescricao()))
                .distinct().collect(java.util.stream.Collectors.joining(", "));
        String descricao = (abateParcial ? "Abate parcial" : "Pagamento") + " — " + descricaoBase;
        String observacao = baixasDoGrupo.stream().map(baixa -> baixa.getItem().getObservacao())
                .filter(texto -> texto != null && !texto.isBlank()).distinct()
                .collect(java.util.stream.Collectors.joining(" • "));
        return new LinhaHistoricoCobranca(primeira.getId(), descricao, primeira.getItem().getReferencia(),
                primeira.getItem().getVencimento(), data, BigDecimal.ZERO, valor,
                StatusItemCobranca.PAGO.name(), false, true, primeira.getItem().getTipo(),
                primeira.getItem().getOrigemId(), primeira.getItem().getDataLancamento(), observacao);
    }

    private String descricaoSemSaldoAnterior(String descricao) {
        return descricao == null ? "" : descricao.replaceFirst("^Saldo de ", "");
    }

    private void validarValorBaixa(BigDecimal valor, BigDecimal saldo) {
        if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("O valor do pagamento deve ser maior que zero.");
        }
        if (valor.compareTo(saldo) > 0) {
            throw new IllegalArgumentException("O pagamento não pode ser maior que o saldo pendente.");
        }
    }

    private void atualizarAtrasos() {
        cobrancas.marcarPendentesComoVencidas(LocalDate.now(), StatusCobranca.PENDENTE, StatusCobranca.VENCIDO);
    }

    private long milissegundos(long inicio, long fim) {
        return (fim - inicio) / 1_000_000;
    }

    private void recalcular(CobrancaMensal cobranca) {
        List<ItemCobranca> lista = itens.findByCobrancaIdOrderByDataLancamentoAscIdAsc(cobranca.getId());
        BigDecimal mensalidades = somarSaldo(lista, TipoLancamentoCobranca.MENSALIDADE, TipoLancamentoCobranca.SALDO_ANTERIOR);
        BigDecimal produtos = somarSaldo(lista, TipoLancamentoCobranca.PEDIDO);
        BigDecimal servicos = somarSaldo(lista, TipoLancamentoCobranca.ORDEM_SERVICO, TipoLancamentoCobranca.OUTRO);
        BigDecimal total = mensalidades.add(produtos).add(servicos);
        BigDecimal totalPago = lista.stream().map(ItemCobranca::getValorPago).reduce(BigDecimal.ZERO, BigDecimal::add);

        cobranca.setMensalidade(mensalidades);
        cobranca.setProdutos(produtos);
        cobranca.setServicos(servicos);
        cobranca.setTotal(total);
        cobranca.setValorPago(totalPago);
        if (!lista.isEmpty() && total.compareTo(BigDecimal.ZERO) == 0) {
            cobranca.setStatus(StatusCobranca.PAGO);
            cobranca.setDataPagamento(LocalDate.now());
        } else if (totalPago.compareTo(BigDecimal.ZERO) > 0) {
            cobranca.setStatus(StatusCobranca.PARCIAL);
            cobranca.setDataPagamento(null);
        } else {
            cobranca.setStatus(cobranca.getVencimento().isBefore(LocalDate.now())
                    ? StatusCobranca.VENCIDO : StatusCobranca.PENDENTE);
            cobranca.setDataPagamento(null);
        }
        cobrancas.save(cobranca);
    }

    private BigDecimal somarSaldo(List<ItemCobranca> lista, TipoLancamentoCobranca... tipos) {
        List<TipoLancamentoCobranca> tiposAceitos = List.of(tipos);
        return lista.stream().filter(item -> tiposAceitos.contains(item.getTipo()))
                .map(ItemCobranca::getSaldoPendente).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
