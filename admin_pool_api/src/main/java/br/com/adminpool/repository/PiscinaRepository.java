package br.com.adminpool.repository;
import br.com.adminpool.model.Piscina;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PiscinaRepository extends JpaRepository<Piscina, Long> {
 @Query("select p from Piscina p where p.ativa = true or p.ativa is null") List<Piscina> findAllAtivas();
 @Query("select p from Piscina p where p.cliente.id = :clienteId and (p.ativa = true or p.ativa is null) order by p.nome") List<Piscina> findByClienteIdOrderByNome(Long clienteId);
 @Query("select p from Piscina p where p.cliente.id in :clienteIds and (p.ativa = true or p.ativa is null)") List<Piscina> findByClienteIdIn(List<Long> clienteIds);
 @Query("select p from Piscina p where p.responsavel.id = :responsavelId and (p.ativa = true or p.ativa is null)") List<Piscina> findByResponsavelId(Long responsavelId);
 @Query("select p from Piscina p where lower(p.responsavel.usuario.login) = lower(:login) and (p.ativa = true or p.ativa is null) order by p.nome") List<Piscina> findByResponsavelUsuarioLoginIgnoreCaseOrderByNome(String login);
 @Query("select count(p) from Piscina p where p.cliente.id = :clienteId and (p.ativa = true or p.ativa is null)") long countByClienteId(Long clienteId);
}
