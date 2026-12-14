package br.com.adminpool.service;

import br.com.adminpool.model.Funcionario;
import br.com.adminpool.model.Perfil;
import br.com.adminpool.model.Usuario;
import br.com.adminpool.repository.FuncionarioRepository;
import br.com.adminpool.repository.UsuarioRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Permite atribuir piscinas ao gestor apenas na base de apresentação. */
@Component
@Order(5)
@ConditionalOnProperty(name = "app.demo.seed", havingValue = "true")
public class GestorColaboradorDemonstracaoService implements ApplicationRunner {
    private final UsuarioRepository usuarios;
    private final FuncionarioRepository funcionarios;

    public GestorColaboradorDemonstracaoService(UsuarioRepository usuarios, FuncionarioRepository funcionarios) {
        this.usuarios = usuarios;
        this.funcionarios = funcionarios;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Usuario gestor = usuarios.findByLoginIgnoreCase("gestor").orElseThrow();
        if (gestor.getPerfil() != Perfil.GESTOR) {
            throw new IllegalStateException("O usuário gestor da demonstração não possui perfil de gestor.");
        }
        if (funcionarios.findByUsuarioLoginIgnoreCase("gestor").isEmpty()) {
            Funcionario registro = new Funcionario();
            registro.setUsuario(gestor);
            funcionarios.save(registro);
        }
    }
}
