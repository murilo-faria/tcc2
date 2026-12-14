package br.com.adminpool.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Reinicia uma vez a numeração quando a base de demonstração estiver livre de pedidos. */
@Component
@Order(6)
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class ReiniciarPedidosDemoService implements ApplicationRunner {
    private static final Logger LOG = LoggerFactory.getLogger(ReiniciarPedidosDemoService.class);
    private final JdbcTemplate jdbc;

    public ReiniciarPedidosDemoService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Integer feito = jdbc.queryForObject("SELECT COUNT(*) FROM demo_ajustes_aplicados WHERE nome = 'reiniciar_pedidos_v2'", Integer.class);
        if (feito != null && feito > 0) return;
        Integer pedidos = jdbc.queryForObject("SELECT COUNT(*) FROM pedidos_produto", Integer.class);
        Integer cobrancas = jdbc.queryForObject("SELECT COUNT(*) FROM itens_cobranca WHERE tipo = 'PEDIDO'", Integer.class);
        if (pedidos == null || pedidos != 0 || cobrancas == null || cobrancas != 0) {
            LOG.warn("Numeração de demonstração não reiniciada: existem pedidos ou cobranças de pedidos.");
            return;
        }
        jdbc.execute("SELECT setval('pedido_codigo_seq', 1, false)");
        jdbc.update("INSERT INTO demo_ajustes_aplicados(nome) VALUES ('reiniciar_pedidos_v2')");
        LOG.info("Numeração de pedidos da demonstração reiniciada para 1.");
    }
}
