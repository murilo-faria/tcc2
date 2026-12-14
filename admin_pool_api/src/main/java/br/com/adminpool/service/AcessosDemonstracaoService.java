package br.com.adminpool.service;

import br.com.adminpool.model.Usuario;
import br.com.adminpool.repository.UsuarioRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Ajusta uma única vez os acessos da base exclusivamente fictícia. */
@Component
@Order(3)
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class AcessosDemonstracaoService implements ApplicationRunner {
    static final String MARCADOR = "acessos_apresentacao_v1";
    private final UsuarioRepository usuarios;
    private final JdbcTemplate jdbc;

    public AcessosDemonstracaoService(UsuarioRepository usuarios, JdbcTemplate jdbc) {
        this.usuarios = usuarios;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Integer aplicados = jdbc.queryForObject(
                "SELECT COUNT(*) FROM demo_ajustes_aplicados WHERE nome = ?",
                Integer.class, MARCADOR);
        if (aplicados != null && aplicados > 0) return;

        Usuario gestor = usuarios.findByLoginIgnoreCase("gestorMurilo").orElseThrow();
        Usuario primeiro = usuarios.findByLoginIgnoreCase("funcionario1").orElseThrow();
        Usuario segundo = usuarios.findByLoginIgnoreCase("colaborador2").orElseThrow();
        verificarDisponibilidade("gestor", gestor);
        verificarDisponibilidade("colaborador1", primeiro);

        gestor.setLogin("gestor");
        gestor.setSenha("$2a$10$KhkemkotuDr4sosM5Ljx5e4Z6XYCyb9Uj7Tm8hxgDYcXX5BSi70b.");
        primeiro.setLogin("colaborador1");
        primeiro.setSenha("$2a$10$gy38lrmPl4rrDdI22NVP5.dj.HHmDequDRksepsAXgRkKQyG23KVq");
        segundo.setSenha("$2a$10$KQiXww9CiYfNXVzZp6bH/uiLSYj6z5LFYDE.eL/gvzcdns788R2zO");
        usuarios.saveAndFlush(gestor);
        usuarios.saveAndFlush(primeiro);
        usuarios.saveAndFlush(segundo);
        jdbc.update("INSERT INTO demo_ajustes_aplicados(nome) VALUES (?)", MARCADOR);
    }

    private void verificarDisponibilidade(String login, Usuario pretendido) {
        usuarios.findByLoginIgnoreCase(login).ifPresent(existente -> {
            if (!existente.getId().equals(pretendido.getId())) {
                throw new IllegalStateException("Login fictício já está em uso: " + login);
            }
        });
    }
}
