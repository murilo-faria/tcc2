part of '../main.dart';

enum _OrdenacaoCobrancas { alfabetica, maiorValor, menorValor }

enum _SituacaoCobranca { todas, emDia, aVencer, atrasadas }

class _CobrancasPageNova extends StatefulWidget {
  const _CobrancasPageNova();

  @override
  State<_CobrancasPageNova> createState() => _CobrancasPageNovaState();
}

class _CobrancasPageNovaState extends State<_CobrancasPageNova> {
  late Future<Map<String, dynamic>> _dados;
  String _busca = '';
  String? _clienteSelecionado;
  String? _mesSelecionado;
  final Set<int> _diasVencimentoSelecionados = {};
  bool _mostrarFiltros = false;
  DateTime? _dataInicial;
  DateTime? _dataFinal;
  _OrdenacaoCobrancas _ordenacao = _OrdenacaoCobrancas.alfabetica;
  _SituacaoCobranca _situacao = _SituacaoCobranca.todas;
  final Set<int> _clientesSelecionados = {};

  @override
  void initState() {
    super.initState();
    _dados = _carregar();
  }

  Future<Map<String, dynamic>> _carregar() async {
    final respostas = await Future.wait([
      apiService.get('/api/cobrancas/clientes'),
      apiService.get('/api/cobrancas/meses'),
      apiService.get('/api/clientes'),
    ]);
    if (respostas[0].statusCode != 200 ||
        respostas[1].statusCode != 200 ||
        respostas[2].statusCode != 200) {
      throw Exception('Não foi possível carregar as cobranças.');
    }
    final meses = jsonDecode(respostas[1].body) as List<dynamic>;
    final cobrancas = await Future.wait(
      meses.map((mes) async {
        final resposta = await apiService.get('/api/cobrancas?referencia=$mes');
        return resposta.statusCode == 200
            ? jsonDecode(resposta.body) as List<dynamic>
            : <dynamic>[];
      }),
    );
    return {
      'resumos': jsonDecode(respostas[0].body) as List<dynamic>,
      'meses': meses,
      'clientesCadastrados': jsonDecode(respostas[2].body) as List<dynamic>,
      'cobrancas': cobrancas.expand((itens) => itens).toList(),
    };
  }

  void _atualizar() {
    atualizacaoFinanceira.value++;
    setState(() {
      _clientesSelecionados.clear();
      _dados = _carregar();
    });
  }

  Future<void> _baixarClientesSelecionados() async {
    if (_clientesSelecionados.isEmpty) return;
    final dados = await _dados;
    final clientes = (dados['resumos'] as List<dynamic>)
        .cast<Map<String, dynamic>>()
        .where(
          (cliente) => _clientesSelecionados.contains(cliente['clienteId']),
        )
        .toList();
    final total = clientes.fold<num>(
      0,
      (soma, cliente) => soma + ((cliente['totalPendente'] as num?) ?? 0),
    );
    if (!mounted) return;
    final confirmar = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Confirmar baixa em lote?'),
        content: Text(
          'Dar baixa total em ${clientes.length} cliente(s) selecionado(s)?\n\n'
          'Total recebido: ${formatarMoeda(total)}.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Confirmar baixa'),
          ),
        ],
      ),
    );
    if (confirmar != true) return;
    final resposta = await apiService.put(
      '/api/cobrancas/clientes/baixar-total',
      body: {'clienteIds': _clientesSelecionados.toList()},
    );
    if (!mounted) return;
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _atualizar();
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('${clientes.length} cliente(s) com baixa confirmada.'),
        ),
      );
    } else {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Não foi possível concluir a baixa em lote.'),
        ),
      );
    }
  }

  DateTime? _data(dynamic valor) => DateTime.tryParse(valor?.toString() ?? '');
  Future<void> _escolherData(bool inicial) async {
    final escolhida = await showDatePicker(
      context: context,
      initialDate: (inicial ? _dataInicial : _dataFinal) ?? DateTime.now(),
      firstDate: DateTime(2020),
      lastDate: DateTime(2100),
    );
    if (escolhida != null)
      setState(
        () => inicial ? _dataInicial = escolhida : _dataFinal = escolhida,
      );
  }

  bool _noPeriodo(Map<String, dynamic> cobranca) {
    final data = _data(cobranca['vencimento']);
    if (data == null) return false;
    final dia = DateTime(data.year, data.month, data.day);
    return (_mesSelecionado == null ||
            cobranca['referencia'] == _mesSelecionado) &&
        (_diasVencimentoSelecionados.isEmpty ||
            _diasVencimentoSelecionados.contains(data.day)) &&
        (_dataInicial == null || !dia.isBefore(_dataInicial!)) &&
        (_dataFinal == null || !dia.isAfter(_dataFinal!));
  }

  bool _naSituacao(Map<String, dynamic> cliente) {
    final total = (cliente['totalPendente'] as num?) ?? 0;
    final atrasado = cliente['possuiAtraso'] == true;
    return switch (_situacao) {
      _SituacaoCobranca.todas => true,
      _SituacaoCobranca.emDia => total == 0,
      _SituacaoCobranca.aVencer => total > 0 && !atrasado,
      _SituacaoCobranca.atrasadas => atrasado,
    };
  }

  Future<void> _gerarRelatorio() async {
    final dados = await _dados;
    final cobrancas = (dados['cobrancas'] as List<dynamic>)
        .cast<Map<String, dynamic>>()
        .where((c) {
          final cliente = (c['cliente'] ?? {})['nome'].toString();
          return (_clienteSelecionado == null ||
                  cliente == _clienteSelecionado) &&
              _noPeriodo(c) &&
              cliente.toLowerCase().contains(_busca);
        })
        .toList();
    if (!mounted) return;
    final total = cobrancas.fold<double>(
      0,
      (soma, item) => soma + ((item['total'] as num?) ?? 0).toDouble(),
    );
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Relatório de cobranças'),
        content: SizedBox(
          width: 620,
          height: 420,
          child: Column(
            children: [
              Align(
                alignment: Alignment.centerLeft,
                child: Text(
                  '${cobrancas.length} cobrança(s) • Total: ${formatarMoeda(total)}',
                  style: const TextStyle(fontWeight: FontWeight.bold),
                ),
              ),
              const Divider(),
              Expanded(
                child: cobrancas.isEmpty
                    ? const Center(
                        child: Text(
                          'Nenhuma cobrança para os filtros escolhidos.',
                        ),
                      )
                    : ListView.separated(
                        itemCount: cobrancas.length,
                        separatorBuilder: (_, __) => const Divider(),
                        itemBuilder: (_, i) {
                          final c = cobrancas[i];
                          return ListTile(
                            title: Text((c['cliente'] ?? {})['nome'] ?? ''),
                            subtitle: Text(
                              '${formatarReferencia(c['referencia'])} • vence ${formatarData(c['vencimento'])} • ${c['status']}',
                            ),
                            trailing: Text(
                              formatarMoeda((c['total'] as num?) ?? 0),
                            ),
                          );
                        },
                      ),
              ),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Fechar'),
          ),
        ],
      ),
    );
  }

  Future<void> _baixarRelatorio() async {
    final dados = await _dados;
    final resumos = dados['resumos'] as List<dynamic>;
    final cliente = _clienteSelecionado == null
        ? null
        : resumos
              .firstWhere(
                (c) => c['clienteNome'] == _clienteSelecionado,
              )['clienteId']
              .toString();
    final consulta = consultaPdf({
      'clienteId': cliente,
      'referencia': _mesSelecionado,
      'diaVencimento': _diasVencimentoSelecionados.isEmpty
          ? null
          : (_diasVencimentoSelecionados.toList()..sort()).join(','),
      'inicio': _dataInicial?.toIso8601String().substring(0, 10),
      'fim': _dataFinal?.toIso8601String().substring(0, 10),
    });
    final resposta = await apiService.get(
      '/api/cobrancas/relatorio.pdf?$consulta',
    );
    if (resposta.statusCode == 200) {
      abrirPdf(resposta, 'relatorio-cobrancas.pdf');
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            'Não foi possível gerar o relatório (${resposta.statusCode}).',
          ),
        ),
      );
    }
  }

  Future<void> _abrirCliente(Map<String, dynamic> cliente) async {
    await showDialog<void>(
      context: context,
      builder: (_) =>
          _PainelCobrancaCliente(cliente: cliente, aoAtualizar: _atualizar),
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
          _CabecalhoResponsivo(
            titulo: 'Cobranças',
            subtitulo:
                'Abra um cliente para conferir, detalhar e baixar cada valor.',
            acao: OutlinedButton.icon(
              onPressed: _baixarRelatorio,
              icon: const Icon(Icons.summarize_outlined),
              label: const Text('Gerar relatório'),
            ),
          ),
          const SizedBox(height: 18),
          if (_clientesSelecionados.isNotEmpty) ...[
            Align(
              alignment: Alignment.centerRight,
              child: FilledButton.icon(
                onPressed: _baixarClientesSelecionados,
                icon: const Icon(Icons.done_all),
                label: Text(
                  'Dar baixa nos selecionados (${_clientesSelecionados.length})',
                ),
              ),
            ),
            const SizedBox(height: 10),
          ],
          Align(
            alignment: Alignment.centerRight,
            child: TextButton.icon(
              onPressed: () =>
                  setState(() => _mostrarFiltros = !_mostrarFiltros),
              icon: Icon(
                _mostrarFiltros
                    ? Icons.keyboard_arrow_up
                    : Icons.keyboard_arrow_down,
              ),
              label: Text(
                _mostrarFiltros ? 'Fechar pesquisa' : 'Abrir pesquisa',
              ),
            ),
          ),
          if (_mostrarFiltros)
            ConstrainedBox(
              constraints: BoxConstraints(
                maxHeight: MediaQuery.of(context).size.width < 600
                    ? MediaQuery.of(context).size.height * .56
                    : double.infinity,
              ),
              child: Scrollbar(
                child: SingleChildScrollView(
                  padding: const EdgeInsets.only(right: 4),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
            const SizedBox(height: 12),
            FutureBuilder<Map<String, dynamic>>(
              future: _dados,
              builder: (_, estado) {
                if (!estado.hasData) return const SizedBox.shrink();
                final dias =
                    (estado.data!['clientesCadastrados'] as List<dynamic>)
                        .where((cliente) => cliente['ativo'] != false)
                        .map((cliente) => cliente['diaVencimento'])
                        .whereType<int>()
                        .toSet()
                        .toList()
                      ..sort();
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      'Filtrar por dia de vencimento',
                      style: TextStyle(fontWeight: FontWeight.w600),
                    ),
                    const SizedBox(height: 8),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        ChoiceChip(
                          label: const Text('Todos'),
                          selected: _diasVencimentoSelecionados.isEmpty,
                          onSelected: (_) => setState(
                            () => _diasVencimentoSelecionados.clear(),
                          ),
                        ),
                        ...dias.map(
                          (dia) => ChoiceChip(
                            label: Text('Dia $dia'),
                            selected: _diasVencimentoSelecionados.contains(dia),
                            onSelected: (selecionado) => setState(() {
                              if (selecionado) {
                                _diasVencimentoSelecionados.add(dia);
                              } else {
                                _diasVencimentoSelecionados.remove(dia);
                              }
                            }),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 16),
                    const Text(
                      'Filtrar por situação',
                      style: TextStyle(fontWeight: FontWeight.w600),
                    ),
                    const SizedBox(height: 8),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        (_SituacaoCobranca.todas, 'Todos'),
                        (_SituacaoCobranca.emDia, 'Em dia'),
                        (_SituacaoCobranca.aVencer, 'A vencer'),
                        (_SituacaoCobranca.atrasadas, 'Atrasados'),
                      ].map((opcao) => ChoiceChip(
                            label: Text(opcao.$2),
                            selected: _situacao == opcao.$1,
                            onSelected: (_) => setState(() => _situacao = opcao.$1),
                          )).toList(),
                    ),
                  ],
                );
              },
            ),
            const SizedBox(height: 16),
            TextField(
              decoration: const InputDecoration(
                prefixIcon: Icon(Icons.search),
                labelText: 'Pesquisar cliente',
                border: OutlineInputBorder(),
              ),
              onChanged: (valor) =>
                  setState(() => _busca = valor.trim().toLowerCase()),
            ),
            const SizedBox(height: 12),
            SizedBox(
              width: MediaQuery.of(context).size.width < 600 ? 220 : 240,
              child: DropdownButtonFormField<_OrdenacaoCobrancas>(
                value: _ordenacao,
                decoration: const InputDecoration(
                  labelText: 'Ordenar lista',
                  isDense: true,
                  border: OutlineInputBorder(),
                ),
                items: const [
                  DropdownMenuItem(
                    value: _OrdenacaoCobrancas.alfabetica,
                    child: Text('Nome: A a Z'),
                  ),
                  DropdownMenuItem(
                    value: _OrdenacaoCobrancas.maiorValor,
                    child: Text('Maior valor primeiro'),
                  ),
                  DropdownMenuItem(
                    value: _OrdenacaoCobrancas.menorValor,
                    child: Text('Menor valor primeiro'),
                  ),
                ],
                onChanged: (valor) {
                  if (valor != null) setState(() => _ordenacao = valor);
                },
              ),
            ),
            const SizedBox(height: 12),
            FutureBuilder<Map<String, dynamic>>(
              future: _dados,
              builder: (_, estado) {
                if (!estado.hasData) return const SizedBox.shrink();
                final resumos = estado.data!['resumos'] as List<dynamic>;
                final clientes =
                    resumos
                        .map((item) => item['clienteNome'].toString())
                        .toList()
                      ..sort();
                final meses =
                    (estado.data!['meses'] as List<dynamic>)
                        .map((item) => item.toString())
                        .toList()
                      ..sort();
                return _FiltrosRelatorio(
                  clientes: clientes,
                  meses: meses,
                  clienteSelecionado: _clienteSelecionado,
                  mesSelecionado: _mesSelecionado,
                  dataInicial: _dataInicial,
                  dataFinal: _dataFinal,
                  aoMudarCliente: (v) =>
                      setState(() => _clienteSelecionado = v),
                  aoMudarMes: (v) => setState(() => _mesSelecionado = v),
                  aoEscolherData: _escolherData,
                  aoLimpar: () => setState(() {
                    _clienteSelecionado = null;
                    _mesSelecionado = null;
                    _diasVencimentoSelecionados.clear();
                    _dataInicial = null;
                    _dataFinal = null;
                    _situacao = _SituacaoCobranca.todas;
                  }),
                );
              },
            ),
                    ],
                  ),
                ),
              ),
            ),
          const SizedBox(height: 12),
          Expanded(
            child: FutureBuilder<Map<String, dynamic>>(
              future: _dados,
              builder: (context, estado) {
                if (estado.connectionState != ConnectionState.done) {
                  return const Center(child: CircularProgressIndicator());
                }
                if (estado.hasError)
                  return Center(child: Text('${estado.error}'));
                final cobrancas = (estado.data!['cobrancas'] as List<dynamic>)
                    .cast<Map<String, dynamic>>();
                final vencimentosPorCliente = {
                  for (final cliente
                      in estado.data!['clientesCadastrados'] as List<dynamic>)
                    cliente['id']: cliente['diaVencimento'],
                };
                final filtroPeriodoAtivo =
                    _mesSelecionado != null ||
                    _diasVencimentoSelecionados.isNotEmpty ||
                    _dataInicial != null ||
                    _dataFinal != null;
                final clientes = (estado.data!['resumos'] as List<dynamic>)
                    .cast<Map<String, dynamic>>()
                    .where((item) {
                      final nome = (item['clienteNome'] ?? '').toString();
                      final id = item['clienteId'];
                      return (_clienteSelecionado == null ||
                              nome == _clienteSelecionado) &&
                          nome.toLowerCase().contains(_busca) &&
                          _naSituacao(item) &&
                          (!filtroPeriodoAtivo ||
                              cobrancas.any(
                                (c) =>
                                    (c['cliente'] ?? {})['id'] == id &&
                                    _noPeriodo(c),
                              ));
                    })
                    .toList();
                clientes.sort((primeiro, segundo) {
                  final nomePrimeiro =
                      (primeiro['clienteNome'] ?? '').toString();
                  final nomeSegundo =
                      (segundo['clienteNome'] ?? '').toString();
                  // Débitos precisam ficar visíveis antes dos clientes sem saldo.
                  // Ordem: atrasado, a vencer e, por último, em dia.
                  int prioridade(Map<String, dynamic> cliente) {
                    if (cliente['possuiAtraso'] == true) return 0;
                    final total = (cliente['totalPendente'] as num?) ?? 0;
                    return total > 0 ? 1 : 2;
                  }

                  final porSituacao = prioridade(primeiro).compareTo(
                    prioridade(segundo),
                  );
                  if (porSituacao != 0) return porSituacao;
                  if (_ordenacao != _OrdenacaoCobrancas.alfabetica) {
                    final totalPrimeiro =
                        (primeiro['totalPendente'] as num?) ?? 0;
                    final totalSegundo =
                        (segundo['totalPendente'] as num?) ?? 0;
                    final porValor = _ordenacao == _OrdenacaoCobrancas.maiorValor
                        ? totalSegundo.compareTo(totalPrimeiro)
                        : totalPrimeiro.compareTo(totalSegundo);
                    if (porValor != 0) return porValor;
                  }
                  return nomePrimeiro.toLowerCase().compareTo(
                    nomeSegundo.toLowerCase(),
                  );
                });
                if (clientes.isEmpty)
                  return const Center(
                    child: Text('Nenhum cliente encontrado.'),
                  );
                return Card(
                  child: ListView.separated(
                    itemCount: clientes.length,
                    separatorBuilder: (_, __) => const Divider(height: 1),
                    itemBuilder: (_, indice) {
                      final cliente = clientes[indice] as Map<String, dynamic>;
                      final clienteId = cliente['clienteId'] as int;
                      final total = (cliente['totalPendente'] as num?) ?? 0;
                      final atrasado = cliente['possuiAtraso'] == true;
                      final diaVencimento = vencimentosPorCliente[clienteId];
                      final titulo = cliente['clienteNome'] ?? '';
                      final quantidade =
                          (cliente['quantidadePendente'] as num?)?.toInt() ?? 0;
                      final celular = MediaQuery.of(context).size.width < 600;
                      return ListTile(
                        onTap: () => _abrirCliente(cliente),
                        leading: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Checkbox(
                              value: _clientesSelecionados.contains(clienteId),
                              shape: const CircleBorder(),
                              onChanged: (marcado) => setState(() {
                                if (marcado == true) {
                                  _clientesSelecionados.add(clienteId);
                                } else {
                                  _clientesSelecionados.remove(clienteId);
                                }
                              }),
                            ),
                            CircleAvatar(
                              backgroundColor: atrasado
                                  ? Colors.red.shade50
                                  : Colors.blue.shade50,
                              child: Icon(
                                atrasado
                                    ? Icons.warning_amber_rounded
                                    : Icons.person_outline,
                                color: atrasado ? Colors.red : Colors.blue,
                              ),
                            ),
                          ],
                        ),
                        title: Text(titulo),
                        subtitle: Text(
                          total == 0
                              ? 'Em dia'
                              : celular && !atrasado
                              ? '$quantidade ${quantidade == 1 ? 'item' : 'itens'} •\nA vencer'
                              : '$quantidade ${quantidade == 1 ? 'item' : 'itens'} ${atrasado ? '• Atrasado' : '• A vencer'}',
                        ),
                        trailing: Column(
                          mainAxisSize: MainAxisSize.min,
                          crossAxisAlignment: CrossAxisAlignment.end,
                          children: [
                            if (diaVencimento is num)
                              Text(
                                'Dia ${diaVencimento.toInt()}',
                                style: const TextStyle(
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            const SizedBox(height: 4),
                            Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                Text(
                                  formatarMoeda(total),
                                  style: const TextStyle(
                                    fontWeight: FontWeight.bold,
                                    fontSize: 16,
                                  ),
                                ),
                                if (!celular) ...[
                                  const SizedBox(width: 8),
                                  const Icon(Icons.chevron_right),
                                ],
                              ],
                            ),
                          ],
                        ),
                      );
                    },
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _PainelCobrancaCliente extends StatefulWidget {
  const _PainelCobrancaCliente({
    required this.cliente,
    required this.aoAtualizar,
  });
  final Map<String, dynamic> cliente;
  final VoidCallback aoAtualizar;

  @override
  State<_PainelCobrancaCliente> createState() => _PainelCobrancaClienteState();
}

class _PainelCobrancaClienteState extends State<_PainelCobrancaCliente> {
  late Future<List<dynamic>> _itens;
  final Set<int> _selecionados = {};
  bool _mostrarPendentes = true;
  bool _mostrarPagos = false;

  int get clienteId => widget.cliente['clienteId'] as int;

  @override
  void initState() {
    super.initState();
    _itens = _carregar();
  }

  Future<List<dynamic>> _carregar() async {
    final resposta = await apiService.get(
      '/api/cobrancas/clientes/$clienteId/itens?pendentes=$_mostrarPendentes&pagos=$_mostrarPagos',
    );
    if (resposta.statusCode != 200)
      throw Exception('Não foi possível carregar os itens.');
    return jsonDecode(resposta.body) as List<dynamic>;
  }

  bool _aberto(Map<String, dynamic> item) =>
      item['status'] == 'PENDENTE' || item['status'] == 'PARCIAL';

  String _referenciaLegivel(dynamic valor) {
    final partes = valor?.toString().split('-') ?? const [];
    if (partes.length != 2) return valor?.toString() ?? '-';
    const meses = [
      'jan', 'fev', 'mar', 'abr', 'mai', 'jun',
      'jul', 'ago', 'set', 'out', 'nov', 'dez',
    ];
    final mes = int.tryParse(partes[1]);
    return mes == null || mes < 1 || mes > 12
        ? valor.toString()
        : '${meses[mes - 1]}/${partes[0]}';
  }

  String _dataLegivel(dynamic valor) {
    final data = DateTime.tryParse(valor?.toString() ?? '');
    if (data == null) return valor?.toString() ?? '-';
    return '${data.day.toString().padLeft(2, '0')}/${data.month.toString().padLeft(2, '0')}/${data.year}';
  }

  void _recarregar() {
    _selecionados.clear();
    widget.aoAtualizar();
    setState(() => _itens = _carregar());
  }

  void _alterarFiltro({bool? pendentes, bool? pagos}) {
    setState(() {
      if (pendentes != null) _mostrarPendentes = pendentes;
      if (pagos != null) _mostrarPagos = pagos;
      _selecionados.clear();
      _itens = _carregar();
    });
  }

  Future<bool> _confirmar(String titulo, String mensagem, String botao) async {
    return await showDialog<bool>(
          context: context,
          builder: (context) => AlertDialog(
            title: Text(titulo),
            content: Text(mensagem),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context, false),
                child: const Text('Cancelar'),
              ),
              FilledButton(
                onPressed: () => Navigator.pop(context, true),
                child: Text(botao),
              ),
            ],
          ),
        ) ??
        false;
  }

  Future<void> _baixarItem(Map<String, dynamic> item) async {
    final saldo = (item['saldoPendente'] as num?) ?? 0;
    final ok = await _confirmar(
      'Confirmar recebimento?',
      'Dar baixa em ${item['descricao']} no valor de ${formatarMoeda(saldo)}?',
      'Confirmar pagamento',
    );
    if (!ok) return;
    final resposta = await apiService.put(
      '/api/cobrancas/itens/${item['id']}/baixar',
      body: {},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) _recarregar();
  }

  Future<void> _estornarBaixa(Map<String, dynamic> item) async {
    final confirmar = await _confirmar(
      'Desfazer baixa?',
      'A baixa de ${item['descricao']} será desfeita e o valor voltará a ficar pendente.',
      'Desfazer baixa',
    );
    if (!confirmar) return;
    final resposta = await apiService.put(
      '/api/cobrancas/itens/${item['id']}/estornar-baixa',
      body: {},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _recarregar();
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Não foi possível desfazer a baixa.')),
      );
    }
  }

  Future<void> _excluirCobrancaDeOrigem(Map<String, dynamic> item) async {
    final confirmar = await _confirmar(
      'Excluir cobrança?',
      'Deseja excluir ${item['descricao']}? A cobrança, os pagamentos vinculados e os saldos transferidos serão apagados. Se houver pedido ou OS de origem, também será excluído. Esta ação é definitiva.',
      'Excluir',
    );
    if (!confirmar) return;
    final resposta = await apiService.delete(
      '/api/cobrancas/itens/${item['id']}/origem',
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _recarregar();
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Não foi possível excluir este registro.'),
        ),
      );
    }
  }

  Future<void> _editarValorMensalidade(Map<String, dynamic> item) async {
    final valorAtual = (item['saldoPendente'] as num?) ?? 0;
    final controlador = TextEditingController(
      text: valorAtual.toStringAsFixed(2).replaceAll('.', ','),
    );
    final observacao = TextEditingController(text: item['observacao']?.toString() ?? '');
    final resultado = await showDialog<Map<String, dynamic>>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Alterar mensalidade'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: controlador,
              autofocus: true,
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
              decoration: const InputDecoration(
                labelText: 'Novo valor a cobrar neste mês',
                prefixText: 'R\$ ',
                helperText: 'Não altera o valor das próximas mensalidades.',
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: observacao,
              maxLines: 3,
              decoration: const InputDecoration(
                labelText: 'Observação do ajuste',
                hintText: 'Ex.: Bomba ficou sem funcionar por 15 dias',
                border: OutlineInputBorder(),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(
              context,
              {
                'valor': double.tryParse(controlador.text.replaceAll(',', '.')),
                'observacao': observacao.text.trim(),
              },
            ),
            child: const Text('Salvar valor'),
          ),
        ],
      ),
    );
    final valor = resultado?['valor'] as double?;
    if (valor == null || valor <= 0) {
      if (mounted && resultado != null) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Informe um valor maior que R\$ 0,00.')),
        );
      }
      return;
    }
    final resposta = await apiService.put(
      '/api/cobrancas/itens/${item['id']}/valor',
      body: {'valor': valor, 'observacao': resultado?['observacao']},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _recarregar();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Mensalidade ajustada para este mês.')),
        );
      }
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            resposta.statusCode == 403
                ? 'Seu usuário não tem permissão para alterar a mensalidade.'
                : 'Não foi possível salvar a mensalidade. Tente novamente.',
          ),
        ),
      );
    }
  }

  Future<void> _excluirMensalidade(Map<String, dynamic> item) async {
    final confirmar = await _confirmar(
      'Excluir mensalidade deste mês?',
      'A mensalidade de ${item['descricao']} será removida somente deste mês, junto com os pagamentos vinculados e saldos transferidos. Ela não será gerada novamente neste mês. As próximas mensalidades continuarão normalmente. Esta ação é definitiva.',
      'Excluir mensalidade',
    );
    if (!confirmar) return;
    final resposta = await apiService.delete(
      '/api/cobrancas/itens/${item['id']}/mensalidade',
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _recarregar();
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Não foi possível excluir a mensalidade.')),
      );
    }
  }

  Future<void> _baixarSelecionados() async {
    if (_selecionados.isEmpty) return;
    final ok = await _confirmar(
      'Confirmar itens selecionados?',
      'Dar baixa em ${_selecionados.length} item(ns) selecionado(s)?',
      'Confirmar recebimento',
    );
    if (!ok) return;
    final resposta = await apiService.put(
      '/api/cobrancas/itens/baixar',
      body: {'itemIds': _selecionados.toList()},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) _recarregar();
  }

  Future<void> _baixarTotal() async {
    final total = (widget.cliente['totalPendente'] as num?) ?? 0;
    final ok = await _confirmar(
      'Confirmar pagamento total?',
      'Todos os valores pendentes de ${widget.cliente['clienteNome']} serão baixados. Total: ${formatarMoeda(total)}.',
      'Confirmar pagamento total',
    );
    if (!ok) return;
    final resposta = await apiService.put(
      '/api/cobrancas/clientes/$clienteId/baixar-total',
      body: {},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) _recarregar();
  }

  Future<void> _baixarParcial() async {
    if (_selecionados.length != 1) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Selecione exatamente um item para dar baixa parcial.')),
      );
      return;
    }
    final itensAtuais = await _itens;
    final item = itensAtuais.cast<Map<String, dynamic>>().firstWhere(
      (item) => item['id'] == _selecionados.first,
    );
    if (!_aberto(item)) return;
    final saldo = (item['saldoPendente'] as num?) ?? 0;
    final controlador = TextEditingController();
    final valor = await showDialog<double>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('Baixa parcial — ${item['descricao']}'),
        content: TextField(
          controller: controlador,
          autofocus: true,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          decoration: InputDecoration(
            labelText: 'Valor recebido',
            prefixText: 'R\$ ',
            helperText: 'Saldo atual: ${formatarMoeda(saldo)}',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancelar'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(
              context,
              double.tryParse(controlador.text.replaceAll(',', '.')),
            ),
            child: const Text('Confirmar baixa parcial'),
          ),
        ],
      ),
    );
    if (valor == null || valor <= 0) return;
    final resposta = await apiService.put(
      '/api/cobrancas/itens/${item['id']}/baixar',
      body: {'valor': valor},
    );
    if (resposta.statusCode >= 200 && resposta.statusCode < 300) {
      _recarregar();
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Confira o valor informado.')),
      );
    }
  }

  Future<void> _gerarHistoricoPdf() async {
    if (_selecionados.isEmpty) return;
    final ids = _selecionados.join(',');
    final resposta = await apiService.get(
      '/api/cobrancas/clientes/$clienteId/historico.pdf?pendentes=$_mostrarPendentes&pagos=$_mostrarPagos&itemIds=$ids',
    );
    if (resposta.statusCode == 200) {
      abrirPdf(resposta, 'historico-${widget.cliente['clienteNome']}.pdf');
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            'Não foi possível gerar o histórico (${resposta.statusCode}).',
          ),
        ),
      );
    }
  }

  Future<void> _abrirDetalhes(Map<String, dynamic> item) async {
    final detalhes = await _carregarDetalhes(item);
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(item['descricao'] ?? 'Detalhes'),
        content: SizedBox(
          width: 520,
          child: _ConteudoDetalheCobranca(item: item, detalhes: detalhes),
        ),
        actions: [
          FilledButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Fechar'),
          ),
        ],
      ),
    );
  }

  Future<dynamic> _carregarDetalhes(
    Map<String, dynamic> item, [
    int nivel = 0,
  ]) async {
    if (nivel > 6) return null;
    final origemId = item['origemId'];
    if (item['tipo'] == 'PEDIDO' && origemId != null) {
      final resposta = await apiService.get(
        '/api/pedidos-produto/codigo/$origemId',
      );
      if (resposta.statusCode == 200) return jsonDecode(resposta.body);
    } else if (item['tipo'] == 'ORDEM_SERVICO' && origemId != null) {
      final resposta = await apiService.get('/api/ordens-servico/$origemId');
      if (resposta.statusCode == 200) return jsonDecode(resposta.body);
    } else if (item['tipo'] == 'SALDO_ANTERIOR' && origemId != null) {
      final resposta = await apiService.get('/api/cobrancas/itens/$origemId');
      if (resposta.statusCode == 200) {
        return _carregarDetalhes(
          jsonDecode(resposta.body) as Map<String, dynamic>,
          nivel + 1,
        );
      }
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final celular = MediaQuery.of(context).size.width < 600;
    return AlertDialog(
      insetPadding: EdgeInsets.all(celular ? 18 : 24),
      title: Text('Valores a receber — ${widget.cliente['clienteNome']}'),
      content: SizedBox(
        width: celular ? double.maxFinite : 780,
        height: celular ? 470 : 520,
        child: Column(
          children: [
            Wrap(
              spacing: 10,
              runSpacing: 8,
              children: [
                FilledButton.icon(
                  onPressed: _baixarTotal,
                  icon: const Icon(Icons.done_all),
                  label: const Text('Confirmar pagamento total'),
                ),
                OutlinedButton.icon(
                  onPressed: _baixarParcial,
                  icon: const Icon(Icons.payments_outlined),
                  label: const Text('Baixa parcial selecionada'),
                ),
                OutlinedButton.icon(
                  onPressed: _selecionados.isEmpty ? null : _gerarHistoricoPdf,
                  icon: const Icon(Icons.picture_as_pdf_outlined),
                  label: const Text('Gerar PDF'),
                ),
                OutlinedButton.icon(
                  onPressed: _selecionados.isEmpty ? null : _baixarSelecionados,
                  icon: const Icon(Icons.checklist),
                  label: Text('Baixar selecionados (${_selecionados.length})'),
                ),
              ],
            ),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 4,
              children: [
                FilterChip(
                  label: const Text('Pendentes'),
                  selected: _mostrarPendentes,
                  onSelected: (valor) => _alterarFiltro(pendentes: valor),
                ),
                FilterChip(
                  label: const Text('Pagos'),
                  selected: _mostrarPagos,
                  onSelected: (valor) => _alterarFiltro(pagos: valor),
                ),
              ],
            ),
            const SizedBox(height: 10),
            const Divider(height: 1),
            Expanded(
              child: FutureBuilder<List<dynamic>>(
                future: _itens,
                builder: (_, estado) {
                  if (!estado.hasData)
                    return const Center(child: CircularProgressIndicator());
                  if (estado.hasError)
                    return Center(child: Text('${estado.error}'));
                  if (estado.data!.isEmpty)
                    return const Center(
                      child: Text(
                        'Nenhum lançamento para os filtros selecionados.',
                      ),
                    );
                  return ListView.separated(
                    itemCount: estado.data!.length,
                    separatorBuilder: (_, __) => const Divider(height: 1),
                    itemBuilder: (_, indice) {
                      final item = estado.data![indice] as Map<String, dynamic>;
                      final aberto = _aberto(item);
                      final registroPagamento = item['registroPagamento'] == true;
                      final podeExcluirOrigem = !registroPagamento && item['tipo'] != 'MENSALIDADE';
                      final podeEditarMensalidade = item['status'] == 'PENDENTE' &&
                          !registroPagamento && item['tipo'] == 'MENSALIDADE';
                      final podeExcluirMensalidade = !registroPagamento && item['tipo'] == 'MENSALIDADE';
                      final observacao = (item['observacao'] ?? '').toString().trim();
                      final id = item['id'] as int;
                      final valor = formatarMoeda(
                        ((aberto ? item['saldoPendente'] : item['valorPago'])
                                as num?) ??
                            0,
                      );
                      return ListTile(
                        contentPadding: EdgeInsets.symmetric(
                          horizontal: celular ? 2 : 16,
                        ),
                        onTap: () => _abrirDetalhes(item),
                        leading: registroPagamento
                            ? const Icon(Icons.payments_outlined, color: Colors.green)
                            : Checkbox(
                                value: _selecionados.contains(id),
                                onChanged: aberto
                                    ? (marcado) => setState(
                                        () => marcado == true
                                            ? _selecionados.add(id)
                                            : _selecionados.remove(id),
                                      )
                                    : null,
                              ),
                        title: Text(
                          formatarDescricaoComReferencia(item['descricao'] ?? item['tipo'] ?? ''),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                        subtitle: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              registroPagamento
                                  ? 'Referente a: ${_referenciaLegivel(item['referencia'])} • Pago em: ${_dataLegivel(item['data'])}'
                                  : celular
                                  ? '${formatarReferencia(item['referencia'])} • vence ${formatarData(item['vencimento'])}\n$valor • ${item['atrasado'] == true ? 'ATRASADO' : item['status']}'
                                  : '${formatarReferencia(item['referencia'])} • vence ${formatarData(item['vencimento'])} • ${item['atrasado'] == true ? 'ATRASADO' : item['status']}',
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                            ),
                            if (observacao.isNotEmpty)
                              Container(
                                width: double.infinity,
                                margin: const EdgeInsets.only(top: 6),
                                padding: const EdgeInsets.all(8),
                                decoration: BoxDecoration(
                                  color: Colors.blue.shade50,
                                  borderRadius: BorderRadius.circular(6),
                                ),
                                child: Text('Observação: $observacao'),
                              ),
                          ],
                        ),
                        trailing: registroPagamento
                            ? Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Text(
                                    valor,
                                    style: const TextStyle(fontWeight: FontWeight.bold),
                                  ),
                                  IconButton(
                                    tooltip: 'Ver detalhes do pedido',
                                    onPressed: () => _abrirDetalhes(item),
                                    icon: const Icon(Icons.visibility_outlined),
                                  ),
                                ],
                              )
                            : celular
                            ? PopupMenuButton<String>(
                                tooltip: 'Opções da cobrança',
                                onSelected: (opcao) {
                                  if (opcao == 'confirmar') {
                                    _baixarItem(item);
                                  } else if (opcao == 'estornar') {
                                    _estornarBaixa(item);
                                  } else if (opcao == 'excluirPedido') {
                                    _excluirCobrancaDeOrigem(item);
                                  } else if (opcao == 'editarMensalidade') {
                                    _editarValorMensalidade(item);
                                  } else if (opcao == 'excluirMensalidade') {
                                    _excluirMensalidade(item);
                                  }
                                },
                                itemBuilder: (_) => [
                                  PopupMenuItem(
                                    value: aberto ? 'confirmar' : 'estornar',
                                    child: Text(
                                      aberto
                                          ? 'Confirmar pagamento'
                                          : 'Desfazer baixa',
                                    ),
                                  ),
                                  if (podeExcluirOrigem)
                                    const PopupMenuItem(
                                      value: 'excluirPedido',
                                      child: Text('Excluir cobrança'),
                                    ),
                                  if (podeEditarMensalidade)
                                    const PopupMenuItem(
                                      value: 'editarMensalidade',
                                      child: Text('Alterar valor da mensalidade'),
                                    ),
                                  if (podeExcluirMensalidade)
                                    const PopupMenuItem(
                                      value: 'excluirMensalidade',
                                      child: Text('Excluir mensalidade deste mês'),
                                    ),
                                ],
                              )
                            : Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Text(
                                    valor,
                                    style: const TextStyle(
                                      fontWeight: FontWeight.bold,
                                    ),
                                  ),
                                  IconButton(
                                    tooltip: 'Ver detalhes',
                                    onPressed: () => _abrirDetalhes(item),
                                    icon: const Icon(Icons.visibility_outlined),
                                  ),
                                  IconButton(
                                    tooltip: aberto
                                        ? 'Confirmar pagamento'
                                        : 'Desfazer baixa',
                                    onPressed: aberto
                                        ? () => _baixarItem(item)
                                        : () => _estornarBaixa(item),
                                    icon: Icon(
                                      aberto
                                          ? Icons.check_circle_outline
                                          : Icons.undo_outlined,
                                      color: aberto
                                          ? Colors.green
                                          : Colors.orange,
                                    ),
                                  ),
                                  if (podeExcluirOrigem)
                                    IconButton(
                                      tooltip: 'Excluir cobrança',
                                      onPressed: () => _excluirCobrancaDeOrigem(item),
                                      icon: const Icon(
                                        Icons.delete_outline,
                                        color: Colors.red,
                                      ),
                                    ),
                                  if (podeEditarMensalidade)
                                    IconButton(
                                      tooltip: 'Alterar valor da mensalidade',
                                      onPressed: () => _editarValorMensalidade(item),
                                      icon: const Icon(Icons.edit_outlined),
                                    ),
                                  if (podeExcluirMensalidade)
                                    IconButton(
                                      tooltip: 'Excluir mensalidade deste mês',
                                      onPressed: () => _excluirMensalidade(item),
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
      actions: [
        TextButton(
          onPressed: () => Navigator.pop(context),
          child: const Text('Fechar'),
        ),
      ],
    );
  }
}

class _ConteudoDetalheCobranca extends StatelessWidget {
  const _ConteudoDetalheCobranca({required this.item, required this.detalhes});
  final Map<String, dynamic> item;
  final dynamic detalhes;

  @override
  Widget build(BuildContext context) {
    if (detalhes is List) {
      final produtos = detalhes as List<dynamic>;
      return SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: produtos.map((linha) {
            final produto = linha['produto'] ?? {};
            return ListTile(
              leading: const Icon(Icons.shopping_bag_outlined),
              title: Text(produto['nome'] ?? 'Produto'),
              subtitle: Text(
                '${linha['quantidade']} unidade(s) × ${formatarMoeda((linha['valorUnitario'] as num?) ?? 0)}',
              ),
              trailing: Text(formatarMoeda((linha['totalVenda'] as num?) ?? 0)),
            );
          }).toList(),
        ),
      );
    }
    if (detalhes is Map) {
      final os = detalhes as Map<String, dynamic>;
      return Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(os['descricao'] ?? ''),
          const SizedBox(height: 12),
          Text('Data do serviço: ${formatarData(os['dataServico'])}'),
          Text('Custo: ${formatarMoeda((os['valorCusto'] as num?) ?? 0)}'),
          Text(
            'Cobrado do cliente: ${formatarMoeda((os['valorCobrado'] as num?) ?? 0)}',
          ),
          Text('Pago por: ${os['pagoPor'] ?? '-'}'),
          Text('Situação: ${os['status'] ?? '-'}'),
        ],
      );
    }
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (item['vencimento'] != null) Text('Vencimento: ${formatarData(item['vencimento'])}'),
        Text(
          'Valor original: ${formatarMoeda((item['valorOriginal'] as num?) ?? 0)}',
        ),
        Text(
          'Valor recebido: ${formatarMoeda((item['valorPago'] as num?) ?? 0)}',
        ),
        Text('Saldo: ${formatarMoeda((item['saldoPendente'] as num?) ?? 0)}'),
      ],
    );
  }
}
