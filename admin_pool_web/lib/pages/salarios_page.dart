part of '../main.dart';

class _SalariosPageNova extends StatefulWidget {
  const _SalariosPageNova({required this.gestor});
  final bool gestor;

  @override
  State<_SalariosPageNova> createState() => _SalariosPageNovaState();
}

class _SalariosPageNovaState extends State<_SalariosPageNova> {
  late Future<List<dynamic>> _salarios;
  late Future<Map<String, dynamic>> _produtos;
  late DateTime _mesSelecionado;

  String get _referencia =>
      '${_mesSelecionado.year}-${_mesSelecionado.month.toString().padLeft(2, '0')}';
  DateTime get _mesAtual {
    final agora = DateTime.now();
    return DateTime(agora.year, agora.month);
  }

  DateTime get _proximoMes => DateTime(_mesAtual.year, _mesAtual.month + 1);
  DateTime get _mesAnterior => DateTime(_mesAtual.year, _mesAtual.month - 1);
  bool _mesIgual(DateTime primeiro, DateTime segundo) =>
      primeiro.year == segundo.year && primeiro.month == segundo.month;

  String _nomeMes(DateTime mes) {
    const nomes = [
      'janeiro',
      'fevereiro',
      'março',
      'abril',
      'maio',
      'junho',
      'julho',
      'agosto',
      'setembro',
      'outubro',
      'novembro',
      'dezembro',
    ];
    return '${nomes[mes.month - 1]} de ${mes.year}';
  }

  @override
  void initState() {
    super.initState();
    _mesSelecionado = _mesAtual;
    _salarios = _carregar();
    _produtos = _carregarProdutos();
    atualizacaoFinanceira.addListener(_atualizarPorMudancaFinanceira);
  }

  @override
  void dispose() {
    atualizacaoFinanceira.removeListener(_atualizarPorMudancaFinanceira);
    super.dispose();
  }

  void _atualizarPorMudancaFinanceira() {
    if (mounted) _recarregarResumo();
  }

  void _recarregarResumo() {
    setState(() {
      _salarios = _carregar();
      _produtos = _carregarProdutos();
    });
  }

  Future<List<dynamic>> _carregar() async {
    final rota = widget.gestor ? '/api/salarios' : '/api/salarios/meu';
    final resposta = await apiService.get('$rota?referencia=$_referencia');
    if (resposta.statusCode != 200)
      throw Exception('Não foi possível carregar os salários.');
    return jsonDecode(resposta.body) as List<dynamic>;
  }

  Future<Map<String, dynamic>> _carregarProdutos() async {
    final resposta = await apiService.get(
      '/api/pedidos-produto/resultado?referencia=$_referencia',
    );
    if (resposta.statusCode != 200) return const {};
    return jsonDecode(resposta.body) as Map<String, dynamic>;
  }

  Future<void> _abrirReembolsos(Map<String, dynamic> resumo) async {
    final funcionario = resumo['funcionario'] as Map<String, dynamic>;
    await showDialog<void>(
      context: context,
      builder: (_) => _DialogoReembolsos(
        funcionario: funcionario,
        gestor: widget.gestor,
        referencia: _referencia,
        aoAtualizar: () => setState(() => _salarios = _carregar()),
      ),
    );
  }

  Color _cor(Map<String, dynamic> f) => corDoColaborador(f);
  Future<void> _abrirVales() async {
    await showDialog<void>(
      context: context,
      builder: (_) => _DialogoVales(
        referencia: _referencia,
        aoAtualizar: () => setState(() => _salarios = _carregar()),
      ),
    );
  }

  void _selecionarMes(DateTime mes) {
    setState(() {
      _mesSelecionado = mes;
      _salarios = _carregar();
      _produtos = _carregarProdutos();
    });
  }

  Widget _cartaoResumo(Map<String, dynamic> resumo) {
    final funcionario = resumo['funcionario'] ?? {};
    final usuario = funcionario['usuario'] ?? {};
    final totalLimpezas = (resumo['baseMensal'] as num?) ?? 0;
    final salario = (resumo['salario'] as num?) ?? 0;
    final comissaoEmpresa = totalLimpezas - salario;
    final colaborador = usuario['perfil'] != 'GESTOR';
    final reembolsos = (resumo['reembolsos'] as num?) ?? 0;
    final total = (resumo['totalPagar'] as num?) ?? salario + reembolsos;
    final saldoNegativo = (resumo['saldoNegativo'] as num?) ?? 0;
    return Card(
      child: InkWell(
        onTap: () => _abrirReembolsos(resumo),
        child: Padding(
          padding: const EdgeInsets.all(18),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  CircleAvatar(
                    backgroundColor: _cor(funcionario).withValues(alpha: .15),
                    foregroundColor: _cor(funcionario),
                    child: const Icon(Icons.person_outline),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      usuario['nome'] ?? '',
                      style: Theme.of(context).textTheme.titleMedium?.copyWith(
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                  const Icon(Icons.chevron_right),
                ],
              ),
              const Divider(),
              if (widget.gestor)
                Text(
                  'Total limpezas: ${formatarMoeda(totalLimpezas)}',
                  style: const TextStyle(fontWeight: FontWeight.bold),
                ),
              Text('Comissão: ${formatarMoeda(salario)}'),
              if (widget.gestor && colaborador)
                Text('Comissão empresa: ${formatarMoeda(comissaoEmpresa)}'),
              Text('Reembolsos pendentes: ${formatarMoeda(reembolsos)}'),
              Text(
                'Vales do mês: - ${formatarMoeda((resumo['vales'] as num?) ?? 0)}',
              ),
              const SizedBox(height: 6),
              Text(
                'Total a pagar: ${formatarMoeda(total)}',
                style: const TextStyle(
                  fontWeight: FontWeight.bold,
                  color: Colors.blue,
                ),
              ),
              if (saldoNegativo > 0) ...[
                const SizedBox(height: 4),
                Text(
                  'Saldo a descontar no próximo mês: ${formatarMoeda(saldoNegativo)}',
                  style: const TextStyle(
                    fontWeight: FontWeight.bold,
                    color: Colors.red,
                  ),
                ),
              ],
              const SizedBox(height: 6),
              Text(
                '${resumo['piscinas']} piscina(s) • ${resumo['clientes']} cliente(s)',
                style: const TextStyle(color: Colors.black54),
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: EdgeInsets.all(
        MediaQuery.of(context).size.width < 600 ? 16 : 28,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            widget.gestor ? 'Salários' : 'Meu salário',
            style: Theme.of(
              context,
            ).textTheme.headlineMedium?.copyWith(fontWeight: FontWeight.bold),
          ),
          if (widget.gestor)
            Align(
              alignment: Alignment.centerRight,
              child: Wrap(
                spacing: 8,
                children: [
                  OutlinedButton.icon(
                    onPressed: _recarregarResumo,
                    icon: const Icon(Icons.refresh_outlined),
                    label: const Text('Atualizar'),
                  ),
                  OutlinedButton.icon(
                    onPressed: _abrirVales,
                    icon: const Icon(Icons.payments_outlined),
                    label: const Text('Vale'),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 12),
          Text(
            'Referência: ${_nomeMes(_mesSelecionado)}',
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.bold),
          ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 8,
            children: [
              ChoiceChip(
                label: Text('Mês anterior — ${_nomeMes(_mesAnterior)}'),
                selected: _mesIgual(_mesSelecionado, _mesAnterior),
                onSelected: (_) => _selecionarMes(_mesAnterior),
              ),
              ChoiceChip(
                label: Text('Mês atual — ${_nomeMes(_mesAtual)}'),
                selected: _mesIgual(_mesSelecionado, _mesAtual),
                onSelected: (_) => _selecionarMes(_mesAtual),
              ),
              ChoiceChip(
                label: Text('Próximo mês — ${_nomeMes(_proximoMes)}'),
                selected: _mesIgual(_mesSelecionado, _proximoMes),
                onSelected: (_) => _selecionarMes(_proximoMes),
              ),
            ],
          ),
          const SizedBox(height: 18),
          Expanded(
            child: FutureBuilder<List<dynamic>>(
              future: _salarios,
              builder: (_, estado) {
                if (!estado.hasData)
                  return const Center(child: CircularProgressIndicator());
                if (estado.hasError)
                  return Center(child: Text('${estado.error}'));
                if (estado.data!.isEmpty)
                  return const Center(
                    child: Text('Nenhum salário encontrado.'),
                  );
                final salarios = estado.data!.cast<Map<String, dynamic>>();
                return ListView(
                  children: [
                    Wrap(
                      spacing: 14,
                      runSpacing: 14,
                      children: [
                        if (widget.gestor)
                          SizedBox(
                            width: 390,
                            child: _CartaoCaixaMensal(
                              salarios: salarios,
                              produtos: _produtos,
                            ),
                          ),
                        ...salarios.map(
                          (item) =>
                              SizedBox(width: 390, child: _cartaoResumo(item)),
                        ),
                      ],
                    ),
                    if (!widget.gestor) ...[
                      const SizedBox(height: 28),
                      const Text(
                        'Roteiro semanal',
                        style: TextStyle(
                          fontSize: 20,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                      const SizedBox(height: 12),
                      const _RoteiroSemanal(),
                    ],
                  ],
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _CartaoCaixaMensal extends StatelessWidget {
  const _CartaoCaixaMensal({required this.salarios, required this.produtos});

  final List<Map<String, dynamic>> salarios;
  final Future<Map<String, dynamic>> produtos;

  bool _ehGestor(Map<String, dynamic> resumo) =>
      (resumo['funcionario']?['usuario']?['perfil'] ?? '') == 'GESTOR';

  @override
  Widget build(BuildContext context) {
    final limpezasMurilo = salarios
        .where(_ehGestor)
        .fold<num>(
          0,
          (soma, item) => soma + ((item['baseMensal'] as num?) ?? 0),
        );
    final comissaoEmpresa = salarios
        .where((item) => !_ehGestor(item))
        .fold<num>(0, (soma, item) {
          final total = (item['baseMensal'] as num?) ?? 0;
          final comissao = (item['salario'] as num?) ?? 0;
          return soma + total - comissao;
        });
    final limpezas = salarios.fold<num>(
      0,
      (soma, item) => soma + ((item['baseMensal'] as num?) ?? 0),
    );
    final comissaoColaboradores = salarios
        .where((item) => !_ehGestor(item))
        .fold<num>(
          0,
          (soma, item) => soma + ((item['salario'] as num?) ?? 0),
        );
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(18),
        child: FutureBuilder<Map<String, dynamic>>(
          future: produtos,
          builder: (_, estado) {
            final lucroProdutos = (estado.data?['lucroBruto'] as num?) ?? 0;
            final faturamentoBruto = limpezas + lucroProdutos;
            final lucroEmpresa = faturamentoBruto - comissaoColaboradores;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    const CircleAvatar(
                      child: Icon(Icons.account_balance_wallet_outlined),
                    ),
                    const SizedBox(width: 12),
                    Text(
                      'Caixa mensal',
                      style: Theme.of(context).textTheme.titleMedium?.copyWith(
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ],
                ),
                const Divider(),
                Text('Limpezas Murilo: ${formatarMoeda(limpezasMurilo)}'),
                Text('Comissão empresa: ${formatarMoeda(comissaoEmpresa)}'),
                Text(
                  'Comissão colaboradores: ${formatarMoeda(comissaoColaboradores)}',
                ),
                Text('Lucro produtos: ${formatarMoeda(lucroProdutos)}'),
                Text('Limpezas: ${formatarMoeda(limpezas)}'),
                const SizedBox(height: 6),
                Text(
                  'Faturamento bruto: ${formatarMoeda(faturamentoBruto)}',
                  style: const TextStyle(fontWeight: FontWeight.bold),
                ),
                const SizedBox(height: 6),
                Text(
                  'Lucro da empresa: ${formatarMoeda(lucroEmpresa)}',
                  style: const TextStyle(
                    fontWeight: FontWeight.bold,
                    color: Colors.blue,
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}

class _DialogoVales extends StatefulWidget {
  const _DialogoVales({required this.referencia, required this.aoAtualizar});
  final String referencia;
  final VoidCallback aoAtualizar;

  @override
  State<_DialogoVales> createState() => _DialogoValesState();
}

class _DialogoValesState extends State<_DialogoVales> {
  late Future<List<dynamic>> vales;
  late DateTime _mesSelecionado;

  String get _referencia =>
      '${_mesSelecionado.year}-${_mesSelecionado.month.toString().padLeft(2, '0')}';

  String _nomeMes(DateTime mes) {
    const nomes = [
      'janeiro', 'fevereiro', 'março', 'abril', 'maio', 'junho',
      'julho', 'agosto', 'setembro', 'outubro', 'novembro', 'dezembro',
    ];
    return '${nomes[mes.month - 1]} de ${mes.year}';
  }

  @override
  void initState() {
    super.initState();
    _mesSelecionado = DateTime.parse('${widget.referencia}-01');
    vales = carregar();
  }

  Future<List<dynamic>> carregar() async {
    final resposta = await apiService.get('/api/salarios/vales?referencia=$_referencia');
    if (resposta.statusCode != 200)
      throw Exception('Não foi possível carregar os vales.');
    return jsonDecode(resposta.body) as List<dynamic>;
  }

  void recarregar() {
    widget.aoAtualizar();
    setState(() => vales = carregar());
  }

  void _alterarMes(int diferenca) {
    setState(() {
      _mesSelecionado = DateTime(
        _mesSelecionado.year,
        _mesSelecionado.month + diferenca,
      );
      vales = carregar();
    });
  }

  Future<void> formulario([Map<String, dynamic>? vale]) async {
    final funcionarios = await apiService.get('/api/funcionarios');
    if (funcionarios.statusCode != 200 || !mounted) return;
    final lista = jsonDecode(funcionarios.body) as List<dynamic>;
    int funcionario = (vale?['funcionario'] ?? {})['id'] ?? lista.first['id'];
    String tipo = vale?['tipo'] ?? 'ADIANTAMENTO';
    final valor = TextEditingController(
      text: (vale?['valor'] ?? '').toString(),
    );
    final observacao = TextEditingController(text: vale?['observacao'] ?? '');
    DateTime mesLancamento = vale?['dataLancamento'] == null
        ? _mesSelecionado
        : DateTime.parse('${vale!['dataLancamento']}');
    final salvar = await showDialog<bool>(
      context: context,
      builder: (contexto) => StatefulBuilder(
        builder: (_, setDialogState) => AlertDialog(
          title: Text(vale == null ? 'Novo vale' : 'Editar vale'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              DropdownButtonFormField<int>(
                value: funcionario,
                items: lista
                    .map<DropdownMenuItem<int>>(
                      (item) => DropdownMenuItem(
                        value: item['id'],
                        child: Text((item['usuario'] ?? {})['nome'] ?? ''),
                      ),
                    )
                    .toList(),
                onChanged: vale == null
                    ? (value) => setDialogState(() => funcionario = value!)
                    : null,
                decoration: const InputDecoration(labelText: 'Colaborador'),
              ),
              DropdownButtonFormField<String>(
                value: tipo,
                items: const [
                  DropdownMenuItem(
                    value: 'ADIANTAMENTO',
                    child: Text('Adiantamento'),
                  ),
                  DropdownMenuItem(
                    value: 'DINHEIRO_CLIENTE',
                    child: Text('Dinheiro recebido de cliente'),
                  ),
                ],
                onChanged: (value) => setDialogState(() => tipo = value!),
                decoration: const InputDecoration(labelText: 'Tipo'),
              ),
              TextField(
                controller: valor,
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                ),
                decoration: const InputDecoration(
                  labelText: 'Valor',
                  prefixText: 'R\$ ',
                ),
              ),
              TextField(
                controller: observacao,
                decoration: const InputDecoration(labelText: 'Observação'),
              ),
              const SizedBox(height: 8),
              OutlinedButton.icon(
                onPressed: () async {
                  final escolhido = await showDatePicker(
                    context: contexto,
                    initialDate: mesLancamento,
                    firstDate: DateTime(2020),
                    lastDate: DateTime(DateTime.now().year + 2, 12),
                    helpText: 'MÊS DE LANÇAMENTO DO VALE',
                  );
                  if (escolhido != null) {
                    setDialogState(() => mesLancamento = DateTime(
                          escolhido.year,
                          escolhido.month,
                        ));
                  }
                },
                icon: const Icon(Icons.calendar_month_outlined),
                label: Text('Mês de lançamento — ${_nomeMes(mesLancamento)}'),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(contexto, false),
              child: const Text('Cancelar'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(contexto, true),
              child: const Text('Salvar'),
            ),
          ],
        ),
      ),
    );
    if (salvar != true) return;
    final dados = {
      'funcionarioId': funcionario,
      'tipo': tipo,
      'valor': double.tryParse(valor.text.replaceAll(',', '.')) ?? 0,
      'observacao': observacao.text.trim(),
      'referencia': '${mesLancamento.year}-${mesLancamento.month.toString().padLeft(2, '0')}',
    };
    final resposta = vale == null
        ? await apiService.post('/api/salarios/vales', body: dados)
        : await apiService.put(
            '/api/salarios/vales/${vale['id']}',
            body: dados,
          );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) recarregar();
  }

  Future<void> excluir(Map<String, dynamic> vale) async {
    final resposta = await apiService.delete(
      '/api/salarios/vales/${vale['id']}',
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) recarregar();
  }

  @override
  Widget build(BuildContext context) {
    final celular = MediaQuery.of(context).size.width < 600;
    return AlertDialog(
      insetPadding: EdgeInsets.all(celular ? 18 : 24),
      title: const Text('Vales dos colaboradores'),
      content: SizedBox(
        width: celular ? double.maxFinite : 650,
        height: celular ? 390 : 420,
        child: Column(
          children: [
            Row(
              children: [
                IconButton(
                  tooltip: 'Mês anterior',
                  onPressed: () => _alterarMes(-1),
                  icon: const Icon(Icons.chevron_left),
                ),
                Expanded(
                  child: Text(
                    _nomeMes(_mesSelecionado),
                    textAlign: TextAlign.center,
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
                IconButton(
                  tooltip: 'Próximo mês',
                  onPressed: () => _alterarMes(1),
                  icon: const Icon(Icons.chevron_right),
                ),
              ],
            ),
            const Divider(),
            Expanded(
              child: FutureBuilder<List<dynamic>>(
                future: vales,
                builder: (_, estado) {
            if (!estado.hasData)
              return const Center(child: CircularProgressIndicator());
            if (estado.hasError) return Center(child: Text('${estado.error}'));
            if (estado.data!.isEmpty) {
              return const Center(child: Text('Nenhum vale lançado neste mês.'));
            }
            return ListView.separated(
              itemCount: estado.data!.length,
              separatorBuilder: (_, __) => const Divider(),
              itemBuilder: (_, indice) {
                final vale = estado.data![indice] as Map<String, dynamic>;
                final funcionario = vale['funcionario'] ?? {};
                final usuario = funcionario['usuario'] ?? {};
                final valor = formatarMoeda((vale['valor'] as num?) ?? 0);
                final subtitulo = celular
                    ? '${vale['tipo']} • ${vale['dataLancamento']}\n$valor'
                    : '${vale['tipo']} • ${vale['dataLancamento']}\n${vale['observacao'] ?? ''}';
                return ListTile(
                  contentPadding: EdgeInsets.symmetric(
                    horizontal: celular ? 2 : 16,
                  ),
                  onTap: () => formulario(vale),
                  leading: CircleAvatar(
                    backgroundColor:
                        [
                          Colors.blue,
                          Colors.green,
                          Colors.orange,
                          Colors.deepPurple,
                        ][(funcionario['id'] as int? ?? 0) % 4].withValues(
                          alpha: .15,
                        ),
                    child: const Icon(Icons.person_outline),
                  ),
                  title: Text(
                    usuario['nome'] ?? '',
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  subtitle: Text(
                    subtitulo,
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  isThreeLine: true,
                  trailing: celular
                      ? PopupMenuButton<String>(
                          tooltip: 'Opções do vale',
                          onSelected: (opcao) {
                            if (opcao == 'editar') formulario(vale);
                            if (opcao == 'excluir') excluir(vale);
                          },
                          itemBuilder: (_) => const [
                            PopupMenuItem(
                              value: 'editar',
                              child: Text('Editar vale'),
                            ),
                            PopupMenuItem(
                              value: 'excluir',
                              child: Text('Excluir vale'),
                            ),
                          ],
                        )
                      : Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(valor),
                            IconButton(
                              onPressed: () => formulario(vale),
                              icon: const Icon(Icons.edit_outlined),
                            ),
                            IconButton(
                              onPressed: () => excluir(vale),
                              icon: const Icon(
                                Icons.delete_outline,
                                color: Colors.red,
                              ),
                            ),
                          ],
                        ),
                );
              },
            );
                },
              ),
            ),
          ],
        ),
      ),
      actionsAlignment: MainAxisAlignment.spaceBetween,
      actions: [
        OutlinedButton.icon(
          onPressed: () => formulario(),
          icon: const Icon(Icons.add),
          label: const Text('Novo vale'),
        ),
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Fechar'),
        ),
      ],
    );
  }
}

class _DialogoReembolsos extends StatefulWidget {
  const _DialogoReembolsos({
    required this.funcionario,
    required this.gestor,
    required this.referencia,
    required this.aoAtualizar,
  });
  final Map<String, dynamic> funcionario;
  final bool gestor;
  final String referencia;
  final VoidCallback aoAtualizar;

  @override
  State<_DialogoReembolsos> createState() => _DialogoReembolsosState();
}

class _DialogoReembolsosState extends State<_DialogoReembolsos> {
  late Future<List<dynamic>> _reembolsos;
  late Future<List<dynamic>> _vales;
  late Future<List<dynamic>> _piscinas;

  @override
  void initState() {
    super.initState();
    _reembolsos = _carregar();
    _vales = _carregarVales();
    _piscinas = widget.gestor
        ? _carregarPiscinas()
        : Future<List<dynamic>>.value(const []);
  }

  Future<List<dynamic>> _carregarPiscinas() async {
    final resposta = await apiService.get(
      '/api/salarios/${widget.funcionario['id']}/piscinas?referencia=${widget.referencia}',
    );
    if (resposta.statusCode != 200) {
      throw Exception('Não foi possível carregar a composição da comissão.');
    }
    final piscinas = jsonDecode(resposta.body) as List<dynamic>;
    String chave(dynamic item) {
      var nome = (item['cliente'] ?? '').toString().toLowerCase().trim();
      const acentuadas = 'áàâãäéèêëíìîïóòôõöúùûüç';
      const simples = 'aaaaaeeeeiiiiooooouuuuc';
      for (var i = 0; i < acentuadas.length; i++) {
        nome = nome.replaceAll(acentuadas[i], simples[i]);
      }
      return nome;
    }
    piscinas.sort((a, b) => chave(a).compareTo(chave(b)));
    return piscinas;
  }

  Future<List<dynamic>> _carregar() async {
    final rota = widget.gestor
        ? '/api/salarios/${widget.funcionario['id']}/reembolsos'
        : '/api/salarios/meu/reembolsos';
    final resposta = await apiService.get('$rota?referencia=${widget.referencia}');
    if (resposta.statusCode != 200)
      throw Exception('Não foi possível carregar os reembolsos.');
    return jsonDecode(resposta.body) as List<dynamic>;
  }

  Future<List<dynamic>> _carregarVales() async {
    final rota = widget.gestor
        ? '/api/salarios/vales?funcionarioId=${widget.funcionario['id']}'
        : '/api/salarios/meu/vales';
    final separador = rota.contains('?') ? '&' : '?';
    final resposta = await apiService.get('$rota${separador}referencia=${widget.referencia}');
    if (resposta.statusCode != 200)
      throw Exception('Não foi possível carregar os vales.');
    return jsonDecode(resposta.body) as List<dynamic>;
  }

  Future<void> _compararComProximoMes() async {
    final resposta = await apiService.get(
      '/api/salarios/${widget.funcionario['id']}/comparativo?referencia=${widget.referencia}',
    );
    if (resposta.statusCode != 200 || !mounted) return;
    final itens = jsonDecode(resposta.body) as List<dynamic>;
    final data = DateTime.parse('${widget.referencia}-01');
    final proximo = DateTime(data.year, data.month + 1);
    final nomeProximo = '${proximo.month.toString().padLeft(2, '0')}/${proximo.year}';
    await showDialog<void>(
      context: context,
      builder: (_) => AlertDialog(
        title: const Text('Comparação de mensalidades'),
        content: SizedBox(
          width: 620,
          child: itens.isEmpty
              ? const Text('Nenhum cliente mudou de valor entre esses meses.')
              : ListView.separated(
                  shrinkWrap: true,
                  itemCount: itens.length,
                  separatorBuilder: (_, __) => const Divider(),
                  itemBuilder: (_, indice) {
                    final item = itens[indice] as Map<String, dynamic>;
                    final diferenca = (item['diferenca'] as num?) ?? 0;
                    return ListTile(
                      contentPadding: EdgeInsets.zero,
                      title: Text('${item['cliente']}'),
                      subtitle: Text('${item['piscinas']}\n${formatarReferencia(widget.referencia)}: ${formatarMoeda((item['valorAtual'] as num?) ?? 0)} • $nomeProximo: ${formatarMoeda((item['valorProximo'] as num?) ?? 0)}'),
                      isThreeLine: true,
                      trailing: Text(
                        '${diferenca >= 0 ? '+' : ''}${formatarMoeda(diferenca)}',
                        style: TextStyle(color: diferenca < 0 ? Colors.red : Colors.green, fontWeight: FontWeight.bold),
                      ),
                    );
                  },
                ),
        ),
        actions: [TextButton(onPressed: () => Navigator.pop(context), child: const Text('Fechar'))],
      ),
    );
  }

  Future<void> _pagar(Map<String, dynamic> reembolso) async {
    final confirmar = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Confirmar reembolso?'),
        content: Text(
          'Confirmar o pagamento de ${formatarMoeda((reembolso['valor'] as num?) ?? 0)} ao colaborador?',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Confirmar pagamento'),
          ),
        ],
      ),
    );
    if (confirmar != true) return;
    final resposta = await apiService.put(
      '/api/salarios/reembolsos/${reembolso['id']}/pagar',
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      widget.aoAtualizar();
      setState(() {
        _reembolsos = _carregar();
        _vales = _carregarVales();
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final usuario = widget.funcionario['usuario'] ?? {};
    final celular = MediaQuery.of(context).size.width < 600;
    return AlertDialog(
      insetPadding: EdgeInsets.all(celular ? 18 : 24),
      title: Text('Detalhes — ${usuario['nome'] ?? ''}'),
      content: SizedBox(
        width: celular ? double.maxFinite : 650,
        height: 430,
        child: FutureBuilder<List<dynamic>>(
          future: Future.wait([_piscinas, _reembolsos, _vales]),
          builder: (_, estado) {
            if (!estado.hasData)
              return const Center(child: CircularProgressIndicator());
            if (estado.hasError) return Center(child: Text('${estado.error}'));
            final resultados = estado.data!;
            final piscinas = resultados[0];
            final reembolsos = resultados[1];
            final vales = resultados[2];
            final base = piscinas.fold<num>(
              0,
              (soma, item) => soma + ((item['valor'] as num?) ?? 0),
            );
            return ListView(
              children: [
                if (widget.gestor) ...[
                  const Padding(
                    padding: EdgeInsets.only(bottom: 8),
                    child: Text(
                      'Composição da comissão',
                      style: TextStyle(fontWeight: FontWeight.bold),
                    ),
                  ),
                  Text(
                    'Base: ${formatarMoeda(base)}',
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                  TextButton.icon(
                    onPressed: _compararComProximoMes,
                    icon: const Icon(Icons.compare_arrows_outlined, size: 18),
                    label: const Text('Comparar com o próximo mês'),
                  ),
                  const SizedBox(height: 4),
                  ...piscinas.map((item) {
                    final piscina = item as Map<String, dynamic>;
                    return ListTile(
                      dense: true,
                      contentPadding: EdgeInsets.symmetric(
                        horizontal: celular ? 2 : 16,
                      ),
                      title: Text(piscina['cliente'] ?? ''),
                      subtitle: Text(piscina['piscina'] ?? ''),
                      trailing: Text(
                        formatarMoeda((piscina['valor'] as num?) ?? 0),
                        style: const TextStyle(fontWeight: FontWeight.bold),
                      ),
                    );
                  }),
                  const Divider(height: 28),
                ],
                const Padding(
                  padding: EdgeInsets.only(bottom: 8),
                  child: Text(
                    'Reembolsos',
                    style: TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
                if (reembolsos.isEmpty)
                  const Padding(
                    padding: EdgeInsets.only(bottom: 12),
                    child: Text('Nenhum reembolso lançado neste mês.'),
                  ),
                ...reembolsos.map((item) {
                  final reembolso = item as Map<String, dynamic>;
                  final pendente = reembolso['status'] == 'PENDENTE';
                  final valor = formatarMoeda(
                    (reembolso['valor'] as num?) ?? 0,
                  );
                  return ListTile(
                    contentPadding: EdgeInsets.symmetric(
                      horizontal: celular ? 2 : 16,
                    ),
                    leading: Icon(
                      pendente ? Icons.pending_actions : Icons.check_circle,
                      color: pendente ? Colors.orange : Colors.green,
                    ),
                    title: Text(
                      reembolso['descricao'] ?? '',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    subtitle: Text(
                      celular
                          ? '${reembolso['dataLancamento']} • ${reembolso['status']}\n$valor'
                          : '${reembolso['dataLancamento']} • ${reembolso['status']}',
                    ),
                    trailing: celular && !(widget.gestor && pendente)
                        ? null
                        : Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              if (!celular)
                                Text(
                                  valor,
                                  style: const TextStyle(
                                    fontWeight: FontWeight.bold,
                                  ),
                                ),
                              if (widget.gestor && pendente)
                                IconButton(
                                  tooltip: 'Confirmar reembolso',
                                  onPressed: () => _pagar(reembolso),
                                  icon: const Icon(
                                    Icons.check_circle_outline,
                                    color: Colors.green,
                                  ),
                                ),
                            ],
                          ),
                  );
                }),
                const Divider(height: 28),
                const Padding(
                  padding: EdgeInsets.only(bottom: 8),
                  child: Text(
                    'Vales lançados',
                    style: TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
                if (vales.isEmpty) const Text('Nenhum vale lançado neste mês.'),
                ...vales.map((item) {
                  final vale = item as Map<String, dynamic>;
                  final tipo = vale['tipo'] == 'DINHEIRO_CLIENTE'
                      ? 'Dinheiro recebido de cliente'
                      : 'Adiantamento';
                  final valor =
                      '- ${formatarMoeda((vale['valor'] as num?) ?? 0)}';
                  return ListTile(
                    contentPadding: EdgeInsets.symmetric(
                      horizontal: celular ? 2 : 16,
                    ),
                    leading: const Icon(
                      Icons.payments_outlined,
                      color: Colors.orange,
                    ),
                    title: Text(
                      tipo,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    subtitle: Text(
                      celular
                          ? '${vale['dataLancamento']} • $valor\n${vale['observacao'] ?? ''}'
                          : '${vale['dataLancamento']} • ${vale['observacao'] ?? ''}',
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                    isThreeLine: true,
                    trailing: celular
                        ? null
                        : Text(
                            valor,
                            style: const TextStyle(fontWeight: FontWeight.bold),
                          ),
                  );
                }),
              ],
            );
          },
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Fechar'),
        ),
      ],
    );
  }
}
