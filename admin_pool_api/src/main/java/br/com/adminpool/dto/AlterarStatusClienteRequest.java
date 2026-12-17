package br.com.adminpool.dto;

import java.time.LocalDate;

/** Ativa ou pausa a geração de mensalidades futuras de um cliente. */
public record AlterarStatusClienteRequest(boolean ativo, LocalDate primeiroVencimento) {
}
