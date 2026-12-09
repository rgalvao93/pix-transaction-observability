# API — transaction-service

> Base URL: `http://localhost:8080`

## Contrato OpenAPI

Cada serviço expõe **Swagger UI** e um **contrato OpenAPI 3.1** gerado pelo `springdoc-openapi`:

| Serviço | Swagger UI | Contrato (JSON) |
|---------|------------|-----------------|
| transaction-service | <http://localhost:8080/swagger-ui.html> | <http://localhost:8080/v3/api-docs> |
| external-partner-mock | <http://localhost:8081/swagger-ui.html> | <http://localhost:8081/v3/api-docs> |

O contrato também é **versionado no repositório** em [`api-spec/`](../api-spec/): `transaction-service.openapi.yaml` e `external-partner-mock.openapi.yaml`. O CI regera o contrato a partir dos serviços rodando e falha se houver **drift** (contrato versionado divergente da API implementada). Para atualizar os arquivos versionados localmente, rode `scripts/export-openapi.sh` com os dois serviços no ar.

> Este arquivo é uma referência manual. Em caso de divergência com a API, o contrato OpenAPI (`/v3/api-docs` + `api-spec/`) é a fonte de verdade.

## Autenticação

Todos os endpoints sob `/transactions/**` exigem um header `Authorization: Bearer <jwt>`. Endpoints de infraestrutura (`/actuator/**`) e `/auth/**` são públicos.

### POST /auth/token

Endpoint de **desenvolvimento/teste** que emite um JWT para o `clientId` informado, sem validar credenciais. Não é autenticação real — serve apenas para obter um token e testar os endpoints protegidos localmente, até que um provedor de identidade seja integrado.

```http
POST /auth/token
Content-Type: application/json

{ "clientId": "test-client" }
```

```json
// Response — 200 OK
{ "token": "eyJhbGciOiJIUzI1NiJ9..." }
```

O segredo usado para assinar o token é configurado via `security.jwt.secret` (env var `SECURITY_JWT_SECRET`, **obrigatória e sem default** — ver issue #11).

## POST /transactions

Cria e processa uma transação Pix (cash-in ou cash-out).

### Request

```http
POST /transactions
Content-Type: application/json
Authorization: Bearer <jwt>

{
  "transactionId": "txn-123456",
  "type": "CASH_IN",
  "amount": 150.00,
  "accountId": "acc-789"
}
```

| Campo | Tipo | Obrigatório | Regra |
|-------|------|--------------|-------|
| `transactionId` | string | Sim | Não vazio. Reenviar o mesmo `transactionId` retorna o estado reservado ou o resultado já persistido, sem chamar o parceiro externo novamente. |
| `type` | string | Sim | `CASH_IN` ou `CASH_OUT` (enum `TransactionType`); qualquer outro valor é rejeitado com 400 |
| `amount` | decimal | Sim | Maior que zero |
| `accountId` | string | Sim | Não vazio |

### Response — 200 OK

```json
{
  "transactionId": "txn-123456",
  "status": "PROCESSED",
  "reason": null
}
```

| Campo | Descrição |
|-------|-----------|
| `status` | `PENDING` (em processamento), `PROCESSED`, `FAILED` (falha de negócio) ou `ERROR` (falha técnica) |
| `reason` | Motivo da falha, quando aplicável |

Motivos de `FAILED` conhecidos: `"conta não disponível"` (cash-in), `"saldo insuficiente"` (cash-out), `"limite diário excedido"` (cash-out), `"falha na transferência"` (parceiro recusou). Motivos de `ERROR`: `"falha de comunicação com o parceiro externo"` ou `"transação pendente expirada; reconciliação manual necessária"`.

O `transactionId` é reservado atomicamente no PostgreSQL antes de chamar o parceiro. Uma requisição concorrente com o mesmo identificador recebe **200 OK** com `status: "PENDING"` enquanto a primeira ainda está em andamento; reenvios após a conclusão recebem o resultado persistido. Reservas que permanecem `PENDING` por mais de `transaction.idempotency.pending-ttl` (padrão `PT5M`) são encerradas como `ERROR` com indicação de reconciliação manual, sem repetir a chamada ao parceiro. O TTL é aplicado quando chega um reenvio; a reconciliação do efeito financeiro no parceiro é manual.

### Response — 400 Bad Request

Retornado quando a validação do payload falha (campo ausente, `amount` <= 0, etc).

```json
{
  "timestamp": "2026-07-11T10:00:00Z",
  "status": 400,
  "errors": [
    "amount must be greater than zero"
  ]
}
```

### Response — 401 Unauthorized

Retornado quando o header `Authorization` está ausente ou o token JWT é inválido/expirado.

### Falha de comunicação com o parceiro externo

Quando o `external-partner-mock` não responde dentro do timeout configurado (mesmo após as tentativas de retry — ver `partner.retry.*` em [`architecture.md`](./architecture.md)), a resposta continua **200 OK**, mas com `status: "ERROR"` no corpo — não há um código HTTP de erro dedicado para esse caso.

## Endpoints de Infraestrutura (Spring Boot Actuator)

| Endpoint | Descrição |
|----------|-----------|
| `GET /actuator/health` | Status geral da aplicação (liveness/readiness) |
| `GET /actuator/prometheus` | Métricas no formato Prometheus (`micrometer-registry-prometheus`), coletadas pela stack de observabilidade. |

Ver detalhes em [`OBSERVABILITY.md`](./OBSERVABILITY.md).

## API — external-partner-mock

> Base URL: `http://localhost:8081`

Assim como o `transaction-service`, todos os endpoints sob `/partner/**` exigem `Authorization: Bearer <jwt>`. O token é validado com o **mesmo segredo** (`security.jwt.secret` / env var `SECURITY_JWT_SECRET`) usado pelo `transaction-service` para assiná-lo — o `HttpExternalPartnerClient` gera um token novo a cada chamada.

Duas contas de demonstração são criadas pela migration inicial: `acc-123` (saldo 1000.00) e `acc-789` (saldo 500.00). Os saldos ficam persistidos; qualquer outra `accountId` é tratada como desconhecida (`available: false`).

### POST /partner/verify-balance

```json
// Request
{ "accountId": "acc-789" }

// Response
{ "accountId": "acc-789", "balance": 500.00, "available": true }
```

### POST /partner/transfer

```json
// Request
{ "accountId": "acc-789", "amount": 150.00, "type": "CASH_IN" }

// Response (partnerReference é gerada aleatoriamente no formato psp-ref-<número>)
{ "success": true, "partnerReference": "psp-ref-123456789" }
```

`transfer` aplica o delta (`CASH_IN` soma, `CASH_OUT` subtrai) ao saldo persistido quando `success: true`. Ambos os endpoints simulam latência artificial e uma taxa de falha configuráveis (`partner.mock.latency.min-ms`/`max-ms`, `partner.mock.failure-rate` — ver [`architecture.md`](./architecture.md)); uma falha simulada retorna `success: false` com HTTP 200, não um erro HTTP.

> Uma falha simulada (`success: false` com HTTP 200) **não dispara retry** no `transaction-service` — o retry só ocorre em erro de transporte/HTTP (`RestClientException`: timeout, conexão recusada). A resposta `success: false` é tratada como falha de negócio e vira `FAILED` com motivo `"falha na transferência"`.
