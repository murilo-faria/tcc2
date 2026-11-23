package br.com.adminpool.service;

import br.com.adminpool.model.Cliente;
import br.com.adminpool.model.CobrancaMensal;
import br.com.adminpool.model.Funcionario;
import br.com.adminpool.model.ItemCobranca;
import br.com.adminpool.model.Perfil;
import br.com.adminpool.model.PedidoProduto;
import br.com.adminpool.model.Piscina;
import br.com.adminpool.model.Produto;
import br.com.adminpool.model.ResponsavelPagamento;
import br.com.adminpool.model.StatusCobranca;
import br.com.adminpool.model.StatusItemCobranca;
import br.com.adminpool.model.TipoLancamentoCobranca;
import br.com.adminpool.model.Usuario;
import br.com.adminpool.repository.ClienteRepository;
import br.com.adminpool.repository.CobrancaRepository;
import br.com.adminpool.repository.FuncionarioRepository;
import br.com.adminpool.repository.ItemCobrancaRepository;
import br.com.adminpool.repository.PedidoProdutoRepository;
import br.com.adminpool.repository.PiscinaRepository;
import br.com.adminpool.repository.ProdutoRepository;
import br.com.adminpool.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cria uma massa de dados estritamente fictícia para capturas e demonstrações.
 * Ela só é ativada quando APP_DEMO_SEED=true; em qualquer outro ambiente não é
 * sequer registrada pelo Spring.
 */
@Component
@Order(2)
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class DadosDemonstracaoService implements ApplicationRunner {
    private static final LocalDate VENCIMENTO_ANTERIOR = LocalDate.of(2026, 10, 10);
    private static final LocalDate VENCIMENTO_ATUAL = LocalDate.of(2026, 11, 10);
    private static final BigDecimal DUZENTOS_CINQUENTA = new BigDecimal("250.00");
    private static final BigDecimal TREZENTOS = new BigDecimal("300.00");

    private final UsuarioRepository usuarios;
    private final FuncionarioRepository funcionarios;
    private final ClienteRepository clientes;
    private final PiscinaRepository piscinas;
    private final ProdutoRepository produtos;
    private final PedidoProdutoRepository pedidos;
    private final CobrancaRepository cobrancas;
    private final ItemCobrancaRepository itensCobranca;
    private final PasswordEncoder encoder;
    private final JdbcTemplate jdbc;

    public DadosDemonstracaoService(UsuarioRepository usuarios, FuncionarioRepository funcionarios,
            ClienteRepository clientes, PiscinaRepository piscinas, ProdutoRepository produtos,
            PedidoProdutoRepository pedidos, CobrancaRepository cobrancas,
            ItemCobrancaRepository itensCobranca, PasswordEncoder encoder, JdbcTemplate jdbc) {
        this.usuarios = usuarios;
        this.funcionarios = funcionarios;
        this.clientes = clientes;
        this.piscinas = piscinas;
        this.produtos = produtos;
        this.pedidos = pedidos;
        this.cobrancas = cobrancas;
        this.itensCobranca = itensCobranca;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        limparBancoDemonstracao();
        prepararGestor();
        Funcionario colaborador1 = prepararColaborador1();
        Funcionario colaborador2 = prepararColaborador2();
        List<Produto> catalogo = prepararProdutos();
        for (int numero = 1; numero <= 12; numero++) {
            BigDecimal mensalidade = numero <= 5 || numero == 11 ? DUZENTOS_CINQUENTA : TREZENTOS;
            Cliente cliente = obterOuCriarCliente(numero, mensalidade);
            Piscina piscina = numero <= 10
                    ? obterOuCriarPiscina(numero, cliente, mensalidade,
                            numero <= 4 ? colaborador1 : numero <= 8 ? colaborador2 : null)
                    : null;
            criarPedidoSeNecessario(numero, cliente, piscina, numero <= 4 ? colaborador1
                    : numero <= 8 ? colaborador2 : null, catalogo.get((numero - 1) % catalogo.size()));
            criarCobrancaSeNecessario(cliente, piscina, "2026-10", VENCIMENTO_ANTERIOR,
                    StatusCobranca.VENCIDO, mensalidade);
            criarCobrancaSeNecessario(cliente, piscina, "2026-11", VENCIMENTO_ATUAL,
                    StatusCobranca.PENDENTE, mensalidade);
        }
    }

    /**
     * A demonstração tem uma base exclusiva. Reiniciá-la evita que cadastros
     * reais ou exemplos antigos apareçam nas capturas do TCC.
     */
    private void limparBancoDemonstracao() {
        jdbc.execute("""
                TRUNCATE TABLE
                    baixas_itens_cobranca,
                    itens_cobranca,
                    cobrancas_mensais,
                    usos_cloro_emergencial,
                    cloros_emergenciais,
                    ordens_servico,
                    pedidos_produto,
                    roteiro_atendimentos,
                    reembolsos_colaborador,
                    vales_colaborador,
                    registros_auditoria,
                    piscinas,
                    funcionarios,
                    produtos,
                    clientes,
                    usuarios
                RESTART IDENTITY CASCADE
                """);
    }

    private void prepararGestor() {
        Usuario usuario = usuarios.findByLoginIgnoreCase("gestorMurilo").orElseGet(Usuario::new);
        usuario.setNome("Gestor");
        usuario.setEmail("gestor@adminpool.local");
        usuario.setLogin("gestorMurilo");
        usuario.setSenha(encoder.encode("demo123"));
        usuario.setPerfil(Perfil.GESTOR);
        usuario.setAtivo(true);
        usuarios.save(usuario);
    }

    private Funcionario prepararColaborador1() {
        Usuario usuario = usuarios.findByLoginIgnoreCase("funcionario1").orElseGet(Usuario::new);
        usuario.setNome("Colaborador 1");
        usuario.setEmail("colaborador1@adminpool.local");
        usuario.setLogin("funcionario1");
        usuario.setSenha(encoder.encode("demo123"));
        usuario.setPerfil(Perfil.FUNCIONARIO);
        usuario.setAtivo(true);
        usuarios.save(usuario);
        return funcionarios.findByUsuarioLoginIgnoreCase("funcionario1").orElseGet(() -> {
            Funcionario funcionario = new Funcionario();
            funcionario.setUsuario(usuario);
            funcionario.setPercentualMensalidade(new BigDecimal("75.00"));
            funcionario.setTelefone("(62) 90000-0001");
            funcionario.setEndereco("Rua de Demonstração, 1");
            return funcionarios.save(funcionario);
        });
    }

    private Funcionario prepararColaborador2() {
        Usuario usuario = usuarios.findByLoginIgnoreCase("colaborador2").orElseGet(() -> {
            Usuario novo = new Usuario();
            novo.setNome("Colaborador 2");
            novo.setEmail("colaborador2@adminpool.local");
            novo.setLogin("colaborador2");
            novo.setSenha(encoder.encode("demo123"));
            novo.setPerfil(Perfil.FUNCIONARIO);
            novo.setAtivo(true);
            return usuarios.save(novo);
        });
        usuario.setNome("Colaborador 2");
        usuario.setEmail("colaborador2@adminpool.local");
        usuarios.save(usuario);
        return funcionarios.findByUsuarioLoginIgnoreCase("colaborador2").orElseGet(() -> {
            Funcionario funcionario = new Funcionario();
            funcionario.setUsuario(usuario);
            funcionario.setPercentualMensalidade(new BigDecimal("75.00"));
            funcionario.setTelefone("(62) 90000-0002");
            funcionario.setEndereco("Rua de Demonstração, 2");
            return funcionarios.save(funcionario);
        });
    }

    private List<Produto> prepararProdutos() {
        return List.of(
                produto("Cloro granulado 10 kg", "120.00", "180.00"),
                produto("Algicida de choque", "25.00", "45.00"),
                produto("Clarificante", "18.00", "35.00"),
                produto("Barrilha leve", "15.00", "30.00"),
                produto("Elevador de alcalinidade", "20.00", "40.00"),
                produto("Redutor de pH", "18.00", "36.00"),
                produto("Tablete de cloro 200 g", "60.00", "95.00"),
                produto("Peneira plástica", "20.00", "40.00"),
                produto("Cabo telescópico", "45.00", "80.00"),
                produto("Kit teste de pH", "28.00", "55.00"));
    }

    private Produto produto(String nome, String compra, String venda) {
        return produtos.findAll().stream().filter(produto -> produto.getNome().equalsIgnoreCase(nome))
                .findFirst().orElseGet(() -> {
                    Produto produto = new Produto();
                    produto.setNome(nome);
                    produto.setPrecoCompra(new BigDecimal(compra));
                    produto.setPrecoVenda(new BigDecimal(venda));
                    return produtos.save(produto);
                });
    }

    private Cliente obterOuCriarCliente(int numero, BigDecimal mensalidade) {
        String nome = "Cliente " + numero;
        return clientes.findAll().stream().filter(cliente -> cliente.getNome().equalsIgnoreCase(nome))
                .findFirst().orElseGet(() -> {
                    Cliente cliente = new Cliente();
                    cliente.setNome(nome);
                    cliente.setCpfCnpj(String.format("000.000.000-%02d", numero));
                    cliente.setTelefone(String.format("(62) 90000-%04d", numero));
                    cliente.setEndereco("Rua de Demonstração, " + (100 + numero));
                    cliente.setValorMensalidade(mensalidade);
                    cliente.setDiaVencimento(10);
                    cliente.setPrimeiroVencimento(VENCIMENTO_ANTERIOR);
                    cliente.setAtivo(true);
                    return clientes.save(cliente);
                });
    }

    private Piscina obterOuCriarPiscina(int numero, Cliente cliente, BigDecimal mensalidade,
            Funcionario responsavel) {
        return piscinas.findByClienteIdOrderByNome(cliente.getId()).stream().findFirst().orElseGet(() -> {
            Piscina piscina = new Piscina();
            piscina.setCliente(cliente);
            piscina.setNome("Piscina Teste " + numero);
            piscina.setTipo(numero % 2 == 0 ? "Fibra" : "Alvenaria");
            piscina.setComprimento(new BigDecimal(numero % 2 == 0 ? "6.00" : "5.00"));
            piscina.setLargura(new BigDecimal(numero % 2 == 0 ? "3.00" : "2.50"));
            piscina.setProfundidade(new BigDecimal("1.40"));
            piscina.setDescontoEscada(new BigDecimal("15.00"));
            piscina.setVolumeLitros(piscina.getLitragemCalculada().intValue());
            piscina.setValorMensalidade(mensalidade);
            piscina.setEndereco(cliente.getEndereco());
            piscina.setDiaAtendimento(numero % 2 == 0 ? "Quarta" : "Segunda");
            piscina.setObservacoes("Cadastro fictício para demonstração acadêmica.");
            piscina.setResponsavel(responsavel);
            return piscinas.save(piscina);
        });
    }

    private void criarPedidoSeNecessario(int numero, Cliente cliente, Piscina piscina,
            Funcionario responsavel, Produto produto) {
        long codigo = 1000L + numero;
        if (!pedidos.findByCodigoPedidoOrderByIdAsc(codigo).isEmpty()) return;
        PedidoProduto pedido = new PedidoProduto();
        pedido.setCodigoPedido(codigo);
        pedido.setCliente(cliente);
        pedido.setPiscina(piscina);
        pedido.setFuncionario(responsavel);
        pedido.setProduto(produto);
        pedido.setQuantidade(numero % 3 + 1);
        pedido.setValorUnitario(produto.getPrecoVenda());
        pedido.setPrecoCompraUnitario(produto.getPrecoCompra());
        pedido.setDesconto(BigDecimal.ZERO);
        pedido.setDataPedido(LocalDate.of(2026, 11, Math.min(numero + 1, 22)));
        pedido.setStatus("SOLICITADO");
        pedido.setPagador(ResponsavelPagamento.CLIENTE);
        pedido.setFinanceiroLancado(false);
        pedido.setTipoPedido("PRODUTO");
        pedidos.save(pedido);
    }

    private void criarCobrancaSeNecessario(Cliente cliente, Piscina piscina, String referencia,
            LocalDate vencimento, StatusCobranca status, BigDecimal valor) {
        if (cobrancas.existsByClienteIdAndReferencia(cliente.getId(), referencia)) return;
        CobrancaMensal cobranca = new CobrancaMensal();
        cobranca.setCliente(cliente);
        cobranca.setReferencia(referencia);
        cobranca.setVencimento(vencimento);
        cobranca.setMensalidade(valor);
        cobranca.setProdutos(BigDecimal.ZERO);
        cobranca.setServicos(BigDecimal.ZERO);
        cobranca.setTotal(valor);
        cobranca.setStatus(status);
        cobranca.setValorPago(BigDecimal.ZERO);
        CobrancaMensal salva = cobrancas.save(cobranca);

        ItemCobranca item = new ItemCobranca();
        item.setCobranca(salva);
        item.setResponsavelReferencia(piscina == null ? null : piscina.getResponsavel());
        item.setTipo(TipoLancamentoCobranca.MENSALIDADE);
        item.setDescricao("Mensalidade " + referencia);
        item.setDataLancamento(vencimento.withDayOfMonth(1));
        item.setValorOriginal(valor);
        item.setValorPago(BigDecimal.ZERO);
        item.setStatus(StatusItemCobranca.PENDENTE);
        itensCobranca.save(item);
    }
}
