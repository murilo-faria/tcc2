package br.com.adminpool.repository;

import br.com.adminpool.model.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties={"spring.flyway.enabled=false", "spring.jpa.hibernate.ddl-auto=create-drop"})
class PiscinaInativaJpaTest {
 @Autowired TestEntityManager em;
 @Autowired PiscinaRepository piscinas;
 @Autowired PedidoProdutoRepository pedidos;
 @Test void piscinaOcultadaSaiDasListasMasPermaneceNoPedido() {
  Cliente cliente = new Cliente(); cliente.setNome("Teste"); cliente.setValorMensalidade(BigDecimal.ZERO); em.persist(cliente);
  Piscina piscina = new Piscina(); piscina.setNome("Piscina teste"); piscina.setCliente(cliente); em.persist(piscina);
  PedidoProduto pedido = new PedidoProduto(); pedido.setCliente(cliente); pedido.setPiscina(piscina); pedido.setQuantidade(1); pedido.setValorUnitario(BigDecimal.TEN); em.persist(pedido);
  Long pid = piscina.getId(); Long pedidoId = pedido.getId(); Long cid = cliente.getId();
  piscina.setAtiva(false); em.flush(); em.clear();
  assertTrue(piscinas.findAllAtivas().isEmpty());
  assertTrue(piscinas.findByClienteIdOrderByNome(cid).isEmpty());
  assertEquals(0, piscinas.countByClienteId(cid));
  assertEquals(pid, pedidos.findById(pedidoId).orElseThrow().getPiscina().getId());
 }
}
