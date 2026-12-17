package br.com.adminpool.controller;

import br.com.adminpool.dto.NovoClienteRequest;
import br.com.adminpool.dto.PiscinaCadastroRequest;
import br.com.adminpool.dto.AlterarStatusClienteRequest;
import br.com.adminpool.model.Cliente;
import br.com.adminpool.model.Piscina;
import br.com.adminpool.repository.ClienteRepository;
import br.com.adminpool.repository.FuncionarioRepository;
import br.com.adminpool.repository.PiscinaRepository;
import br.com.adminpool.repository.RoteiroAtendimentoRepository;
import br.com.adminpool.model.RoteiroAtendimento;
import br.com.adminpool.service.RelatorioPdfService;
import br.com.adminpool.service.CobrancaService;
import br.com.adminpool.dto.LinhaRelatorioPdf;
import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/clientes")

public class ClienteController {

    private final ClienteRepository clientes;
    private final PiscinaRepository piscinas;
    private final FuncionarioRepository funcionarios;
    private final RoteiroAtendimentoRepository roteiro;
    private final RelatorioPdfService relatorios;
    private final CobrancaService cobrancas;

    public ClienteController(ClienteRepository clientes, PiscinaRepository piscinas, FuncionarioRepository funcionarios, RoteiroAtendimentoRepository roteiro, RelatorioPdfService relatorios, CobrancaService cobrancas) {
        this.clientes = clientes;
        this.piscinas = piscinas;
        this.funcionarios = funcionarios;
        this.roteiro = roteiro;
        this.relatorios = relatorios;
        this.cobrancas = cobrancas;
    }

    @GetMapping
    public List<Cliente> listar(Authentication auth) {
        boolean gestor=auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_GESTOR"));
        return gestor ? clientes.findAll() : clientes.findResponsaveisPorLogin(auth.getName());
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Cliente> criar(@RequestBody NovoClienteRequest requisicao, Authentication auth) {
        if (!gestor(auth)) {
            throw new org.springframework.security.access.AccessDeniedException("Apenas gestores podem cadastrar clientes.");
        }
        validar(requisicao);

        Cliente cliente = new Cliente();
        cliente.setNome(requisicao.nome().trim());
        cliente.setCpfCnpj(requisicao.cpfCnpj());
        cliente.setTelefone(requisicao.telefone());
        cliente.setEndereco(requisicao.endereco());
        // A tela de clientes apresenta este total. A cobrança mensal continua
        // sendo formada pelos valores das piscinas, mas o cadastro do cliente
        // não pode nascer com R$ 0,00 quando uma mensalidade foi informada.
        cliente.setValorMensalidade(valorMensalidadeTotal(requisicao));
        cliente.setDiaVencimento(requisicao.diaVencimento());
        cliente.setPrimeiroVencimento(requisicao.primeiroVencimento());
        cliente.setAtivo(true);
        Cliente clienteSalvo = clientes.save(cliente);

        criarPiscina(clienteSalvo, new PiscinaCadastroRequest(
                requisicao.piscinaNome(), requisicao.piscinaTipo(), requisicao.piscinaComprimento(),
                requisicao.piscinaLargura(), requisicao.piscinaProfundidade(), requisicao.piscinaDescontoEscada(),
                requisicao.piscinaEndereco(), requisicao.piscinaValorMensalidade() == null
                        ? requisicao.valorMensalidade() : requisicao.piscinaValorMensalidade(),
                requisicao.responsavelId(), requisicao.diaAtendimento()));
        for (PiscinaCadastroRequest piscinaAdicional :
                requisicao.piscinasAdicionais() == null ? List.<PiscinaCadastroRequest>of() : requisicao.piscinasAdicionais()) {
            criarPiscina(clienteSalvo, piscinaAdicional);
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(clienteSalvo);
    }

    private void criarPiscina(Cliente cliente, PiscinaCadastroRequest requisicao) {
        Piscina piscina = new Piscina();
        piscina.setCliente(cliente);
        piscina.setNome(requisicao.nome().trim());
        piscina.setTipo(requisicao.tipo());
        piscina.setComprimento(medidaDaPiscina(requisicao.comprimento(), "comprimento", BigDecimal.ZERO));
        piscina.setLargura(medidaDaPiscina(requisicao.largura(), "largura", BigDecimal.ZERO));
        piscina.setProfundidade(medidaDaPiscina(requisicao.profundidade(), "profundidade", new BigDecimal("1.40")));
        piscina.setDescontoEscada(medidaDaPiscina(requisicao.descontoEscada(), "perda da escada", new BigDecimal("15")));
        if (piscina.getDescontoEscada().compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("A perda da escada não pode ultrapassar 100%.");
        }
        piscina.setVolumeLitros(piscina.getLitragemCalculada().intValue());
        piscina.setEndereco(requisicao.endereco());
        piscina.setDiaAtendimento(requisicao.diaAtendimento());
        piscina.setValorMensalidade(requisicao.valorMensalidade());
        if (requisicao.responsavelId() != null) {
            piscina.setResponsavel(funcionarios.findById(requisicao.responsavelId()).orElseThrow());
        }
        piscinas.save(piscina);
        if (requisicao.diaAtendimento() != null && !requisicao.diaAtendimento().isBlank()
                && !roteiro.existsByClienteIdAndDiaAtendimento(cliente.getId(), requisicao.diaAtendimento())) {
            RoteiroAtendimento atendimento = new RoteiroAtendimento();
            atendimento.setCliente(cliente);
            atendimento.setDiaAtendimento(requisicao.diaAtendimento());
            roteiro.save(atendimento);
        }
    }

    @PutMapping("/{id}")
    public Cliente atualizar(@PathVariable Long id, @RequestBody Cliente cliente) {
        cliente.setId(id);
        return clientes.save(cliente);
    }

    @GetMapping(value = "/relatorio.pdf", produces = "application/pdf")
    public ResponseEntity<byte[]> relatorio(@RequestParam String ids,
                                             @RequestParam(required = false) String responsavel,
                                             Authentication auth) {
        if (!gestor(auth)) {
            throw new org.springframework.security.access.AccessDeniedException("Apenas gestores podem gerar o relatório de clientes.");
        }
        List<Long> ordem = java.util.Arrays.stream(ids.split(","))
                .map(String::trim).filter(valor -> !valor.isEmpty()).map(Long::valueOf).toList();
        Map<Long, Cliente> porId = clientes.findAllById(ordem).stream()
                .collect(Collectors.toMap(Cliente::getId, cliente -> cliente));
        var linhas = ordem.stream().map(porId::get)
                .filter(java.util.Objects::nonNull)
                .flatMap(cliente -> {
                    List<Piscina> piscinasCliente = piscinas.findByClienteIdOrderByNome(cliente.getId());
                    if (piscinasCliente.isEmpty()) {
                        if (responsavel != null && !responsavel.isBlank()) {
                            return java.util.stream.Stream.empty();
                        }
                        return java.util.stream.Stream.of(new LinhaRelatorioPdf(
                                cliente.getNome(), "Sem responsável",
                                cliente.isAtivo() ? "Ativo" : "Inativo",
                                cliente.isAtivo() ? cliente.getValorMensalidade() : BigDecimal.ZERO));
                    }
                    List<Piscina> piscinasFiltradas = piscinasCliente.stream()
                            .filter(piscina -> responsavel == null || responsavel.isBlank()
                                    || piscina.getResponsavel() != null
                                    && responsavel.equalsIgnoreCase(piscina.getResponsavel().getUsuario().getNome()))
                            .toList();
                    boolean variasPiscinas = piscinasFiltradas.size() > 1 || piscinasCliente.size() > 1;
                    return piscinasFiltradas.stream().map(piscina -> {
                        String nomeResponsavel = piscina.getResponsavel() == null
                                ? "Sem responsável"
                                : piscina.getResponsavel().getUsuario().getNome();
                        String nome = variasPiscinas
                                ? cliente.getNome() + " — " + piscina.getNome()
                                : cliente.getNome();
                        BigDecimal valor = cliente.isAtivo() && piscina.getValorMensalidade() != null
                                ? piscina.getValorMensalidade() : BigDecimal.ZERO;
                        return new LinhaRelatorioPdf(nome, nomeResponsavel,
                                cliente.isAtivo() ? "Ativo" : "Inativo", valor);
                    });
                }).toList();
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=relatorio-clientes.pdf")
                .body(relatorios.gerarClientes("Relatório de clientes", "Clientes exibidos conforme os filtros da tela", linhas));
    }

    @PutMapping("/{id}/ativo")
    @Transactional
    public Cliente alterarAtivo(@PathVariable Long id,
                                @RequestBody AlterarStatusClienteRequest requisicao,
                                Authentication auth) {
        if (!gestor(auth)) {
            throw new org.springframework.security.access.AccessDeniedException("Apenas gestores podem inativar clientes.");
        }
        Cliente cliente = clientes.findById(id).orElseThrow();
        if (!requisicao.ativo() && cliente.isAtivo()) {
            cobrancas.congelarResponsavelDaMensalidadeAtual(cliente, null);
        }
        if (requisicao.ativo() && !cliente.isAtivo()) {
            LocalDate hoje = LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo"));
            LocalDate novoVencimento = requisicao.primeiroVencimento() == null
                    ? hoje.plusDays(30) : requisicao.primeiroVencimento();
            if (novoVencimento.isBefore(hoje.withDayOfMonth(1))) {
                throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Escolha uma data deste mês ou futura para o primeiro vencimento.");
            }
            cobrancas.validarReativacao(cliente, novoVencimento);
            cliente.setAtivo(true);
            cliente.setPrimeiroVencimento(novoVencimento);
            cliente.setDiaVencimento(novoVencimento.getDayOfMonth());
            cliente.setDataInativacao(null);
            clientes.save(cliente);
            cobrancas.gerarMensalidadeNaReativacao(cliente, novoVencimento);
        } else if (!requisicao.ativo() && cliente.isAtivo()) {
            cliente.setAtivo(false);
            cliente.setDataInativacao(LocalDate.now(java.time.ZoneId.of("America/Sao_Paulo")));
        }
        return clientes.save(cliente);
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> excluir(@PathVariable Long id) {
        Cliente cliente = clientes.findById(id).orElseThrow();
        if (!piscinas.findByClienteIdOrderByNome(id).isEmpty()) {
            throw new IllegalStateException("Exclua as piscinas vinculadas antes de excluir o cliente.");
        }
        // Ao excluir uma piscina antiga, o roteiro podia ficar sem cliente visível.
        // Ele é um vínculo operacional vazio e precisa sair antes do cadastro.
        roteiro.deleteByClienteId(id);
        clientes.delete(cliente);
        return ResponseEntity.noContent().build();
    }

    private void validar(NovoClienteRequest requisicao) {
        if (requisicao.nome() == null || requisicao.nome().isBlank()) {
            throw new IllegalArgumentException("Informe o nome do cliente.");
        }
        if (requisicao.piscinaNome() == null || requisicao.piscinaNome().isBlank()) {
            throw new IllegalArgumentException("Informe a piscina do cliente.");
        }
        BigDecimal valorPiscina = requisicao.piscinaValorMensalidade() == null
                ? requisicao.valorMensalidade() : requisicao.piscinaValorMensalidade();
        if (valorPiscina == null || valorPiscina.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Informe o valor da piscina.");
        }
        if (requisicao.diaVencimento() == null || requisicao.diaVencimento() < 1 || requisicao.diaVencimento() > 31) {
            throw new IllegalArgumentException("O dia de vencimento deve estar entre 1 e 31.");
        }
        if (requisicao.primeiroVencimento() == null || requisicao.primeiroVencimento().isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("O primeiro vencimento deve ser hoje ou uma data futura.");
        }
        for (PiscinaCadastroRequest piscina : requisicao.piscinasAdicionais() == null
                ? List.<PiscinaCadastroRequest>of() : requisicao.piscinasAdicionais()) {
            if (piscina.nome() == null || piscina.nome().isBlank()) {
                throw new IllegalArgumentException("Informe o nome de cada piscina adicional.");
            }
            if (piscina.valorMensalidade() == null || piscina.valorMensalidade().compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Informe a mensalidade de cada piscina adicional.");
            }
            BigDecimal desconto = medidaDaPiscina(piscina.descontoEscada(), "perda da escada", new BigDecimal("15"));
            if (desconto.compareTo(new BigDecimal("100")) > 0) {
                throw new IllegalArgumentException("A perda da escada não pode ultrapassar 100%.");
            }
            medidaDaPiscina(piscina.comprimento(), "comprimento", BigDecimal.ZERO);
            medidaDaPiscina(piscina.largura(), "largura", BigDecimal.ZERO);
            medidaDaPiscina(piscina.profundidade(), "profundidade", new BigDecimal("1.40"));
        }
    }

    private BigDecimal valorMensalidadeTotal(NovoClienteRequest requisicao) {
        BigDecimal valorPrincipal = requisicao.piscinaValorMensalidade() == null
                ? requisicao.valorMensalidade() : requisicao.piscinaValorMensalidade();
        return (requisicao.piscinasAdicionais() == null ? List.<PiscinaCadastroRequest>of()
                : requisicao.piscinasAdicionais()).stream()
                .map(PiscinaCadastroRequest::valorMensalidade)
                .reduce(valorPrincipal, BigDecimal::add);
    }

    private BigDecimal medidaDaPiscina(BigDecimal valor, String campo, BigDecimal padrao) {
        if (valor == null) return padrao;
        if (valor.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("O " + campo + " não pode ser negativo.");
        }
        return valor;
    }

    private boolean gestor(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_GESTOR"));
    }
}
