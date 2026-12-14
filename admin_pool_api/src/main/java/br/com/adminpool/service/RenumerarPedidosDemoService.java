package br.com.adminpool.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Renumera apenas a massa inicial conhecida, preservando lançamentos e cópia anterior. */
@Component
@Order(4)
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class RenumerarPedidosDemoService implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    public RenumerarPedidosDemoService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Integer feito = jdbc.queryForObject("SELECT COUNT(*) FROM demo_ajustes_aplicados WHERE nome = 'renumerar_pedidos_v1'", Integer.class);
        if (feito != null && feito > 0) return;
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM pedidos_produto", Integer.class);
        Integer esperados = jdbc.queryForObject("SELECT COUNT(DISTINCT codigo_pedido) FROM pedidos_produto WHERE codigo_pedido BETWEEN 1001 AND 1020", Integer.class);
        if (total == null || total != 20 || esperados == null || esperados != 20) return;

        jdbc.execute("CREATE TABLE demo_pedidos_antes_renumeracao AS SELECT * FROM pedidos_produto");
        jdbc.execute("CREATE TABLE demo_cobrancas_antes_renumeracao AS SELECT * FROM itens_cobranca WHERE tipo = 'PEDIDO' AND origem_id BETWEEN 1001 AND 1020");
        jdbc.update("UPDATE itens_cobranca SET descricao = replace(descricao, 'Pedido #' || origem_id, 'Pedido #' || (origem_id - 1000)), origem_id = origem_id - 1000 WHERE tipo = 'PEDIDO' AND origem_id BETWEEN 1001 AND 1020");
        jdbc.update("UPDATE pedidos_produto SET codigo_pedido = codigo_pedido - 1000 WHERE codigo_pedido BETWEEN 1001 AND 1020");
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS pedido_codigo_seq");
        jdbc.execute("SELECT setval('pedido_codigo_seq', 20, true)");
        jdbc.update("INSERT INTO demo_ajustes_aplicados(nome) VALUES ('renumerar_pedidos_v1')");
    }
}
