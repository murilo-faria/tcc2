-- Preserva os registros originais para consulta antes de separar os dias.
CREATE TABLE roteiro_atendimentos_antes_dias_individuais AS
SELECT id, cliente_id, dia_atendimento
FROM roteiro_atendimentos
WHERE dia_atendimento IN ('Segunda e Quinta', 'Terça e Sexta',
    'Quarta e Sexta', 'Quarta e Sábado', 'Seg a Sábado');

INSERT INTO roteiro_atendimentos (cliente_id, dia_atendimento)
SELECT DISTINCT antigo.cliente_id, dias.dia
FROM roteiro_atendimentos_antes_dias_individuais antigo
JOIN (VALUES
    ('Segunda e Quinta', 'Segunda'), ('Segunda e Quinta', 'Quinta'),
    ('Terça e Sexta', 'Terça'), ('Terça e Sexta', 'Sexta'),
    ('Quarta e Sexta', 'Quarta'), ('Quarta e Sexta', 'Sexta'),
    ('Quarta e Sábado', 'Quarta'), ('Quarta e Sábado', 'Sábado'),
    ('Seg a Sábado', 'Segunda'), ('Seg a Sábado', 'Terça'),
    ('Seg a Sábado', 'Quarta'), ('Seg a Sábado', 'Quinta'),
    ('Seg a Sábado', 'Sexta'), ('Seg a Sábado', 'Sábado')
) AS dias(antigo, dia) ON dias.antigo = antigo.dia_atendimento
ON CONFLICT (cliente_id, dia_atendimento) DO NOTHING;

DELETE FROM roteiro_atendimentos
WHERE id IN (SELECT id FROM roteiro_atendimentos_antes_dias_individuais);
