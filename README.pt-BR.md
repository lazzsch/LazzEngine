# LazzEngine

**Um motor modular de desenvolvimento para Minecraft, construído para aplicações de servidor escaláveis, sustentáveis e orientadas a serviços.**

*Construa módulos poderosos para Minecraft com runtime compartilhado, serviços reutilizáveis, ferramentas administrativas avançadas e diagnósticos nativos.*

[![Versão](https://img.shields.io/badge/version-2.0.0--rc.6-orange)](https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.6)
[![Java](https://img.shields.io/badge/Java-21-blue)](https://adoptium.net/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-purple)](https://kotlinlang.org/)
[![Gradle](https://img.shields.io/badge/Gradle-9.4.1-02303A)](https://gradle.org/)
[![Minecraft](https://img.shields.io/badge/Minecraft-1.21.8%20%7C%201.21.10-green)](https://www.minecraft.net/)
[![Paper](https://img.shields.io/badge/Paper-1.21.8%20%7C%201.21.10-white)](https://papermc.io/)
[![API Pública](https://img.shields.io/badge/API-net.lazz%3Alazzengine--api-blue)](docs/API_ARTIFACT.md)
[![GitHub Packages](https://img.shields.io/badge/GitHub%20Packages-net.lazz-blueviolet)](https://github.com/lazzsch/LazzEngine/packages)
[![Release](https://img.shields.io/github/v/release/lazzsch/LazzEngine?include_prereleases&label=release)](https://github.com/lazzsch/LazzEngine/releases/tag/v2.0.0-rc.6)
[![Workflow de release](https://github.com/lazzsch/LazzEngine/actions/workflows/release-engine.yml/badge.svg?branch=feature/lazzengine-v2)](https://github.com/lazzsch/LazzEngine/actions/workflows/release-engine.yml)
[![Publicar API](https://github.com/lazzsch/LazzEngine/actions/workflows/publish-api.yml/badge.svg?branch=feature/lazzengine-v2)](https://github.com/lazzsch/LazzEngine/actions/workflows/publish-api.yml)
[![Testes](https://img.shields.io/badge/tests-116%20registered%20%7C%200%20failures-brightgreen)](docs/TEST_REPORT.md)
[![Build](https://img.shields.io/badge/build-passing-brightgreen)](docs/BUILD_AND_RELEASE.md)

[English](README.md) | **Português (Brasil)**

**Visão geral** · [Recursos](#recursos) · [Arquitetura](#arquitetura) · [Instalação](#instalação) · [Desenvolvimento de Módulos](#desenvolvimento-de-módulos) · [Serviços](#serviços-nativos-e-contratos-públicos) · [Documentação](#documentação)

---

## Visão geral

O LazzEngine é um **runtime modular para servidores Minecraft** mantido pela VoxyGames.
Não é um plugin de utilidades isolado. É a camada de infraestrutura sobre a qual módulos
independentes são desenvolvidos, compilados e distribuídos.

O Core detém o runtime compartilhado: descoberta de serviços, lifecycle de módulos,
resolução de dependências, class loaders, comandos, recursos, renderização de inventários,
arquivos de idioma, tarefas, armazenamento, logs, monitoramento de saúde e diagnósticos.
Módulos externos dependem apenas dos contratos publicados em `lazzengine-api` e são
instalados como jars em `plugins/LazzEngine/modules/`.

O LazzEngine **não substitui** Minecraft, Paper ou a JVM. Ele roda como plugin Paper e
utiliza o lifecycle e as APIs do Paper.

O build Gradle raiz inclui somente `:core` e `:api`. Os módulos externos são desenvolvidos
em projetos Gradle independentes; a pasta raiz `modules/` foi mantida como snapshots de
código legado e não é compilada junto com o motor.

### Plugin tradicional vs. módulo externo

| Plugin tradicional | Módulo externo LazzEngine |
|---|---|
| Normalmente mantém comandos, config, tarefas e serviços próprios | Usa APIs nativas de comando, config, tarefa, log e recursos |
| Cada plugin reimplementa agenda, menus, armazenamento e idioma | Reutiliza os serviços nativos compartilhados |
| Atualizações normalmente exigem reinício do servidor | Suporta SAFE hot reload validado e rollback |
| Integração entre plugins é fraca e acoplada | Contratos tipados, grafo de dependências e pacotes exportados explícitos |
| Erros ficam dispersos em logs independentes | Diagnósticos nativos, agrupamento, saúde e alertas opcionais |
| Dependência de compilação inclui o plugin completo | Dependência `compileOnly` de `net.lazz:lazzengine-api` |

### Modelo de execução

- **Runtime compartilhado:** módulos executam dentro de um lifecycle gerenciado pelo motor.
- **Isolamento:** cada geração de módulo recebe seu próprio `ModuleClassLoader`.
- **Compartilhamento controlado:** apenas pacotes declarados em `exports` são delegados ao
  módulo provedor, preservando uma única identidade `Class` para contratos de API.
- **Serviços tipados:** contratos indexados por `Class<?>`, com dono, versão, geração,
  estado, verificação de dependentes e leases de reload.
- **Lifecycle:** máquina de estados explícita para load, enable, disable, unload e reload.
- **Recursos:** listeners, tarefas, executores, inventários, health checks e outros
  closeables são rastreados pelo motor.
- **Operações:** hot reload validado, backups, snapshots de estado opcionais e rollback.
- **Administração:** módulos, serviços, logs, tarefas, reinícios, saúde e diagnósticos em
  comandos e menus SmartInventory.
- **Diagnósticos:** RC4 adiciona incidentes nativos, agrupamento, persistência, health
  checks, alertas in-game e Discord Webhooks.

## Recursos

### Runtime modular

- Descoberta de jars com descritores `module-<id>.yml`.
- Lifecycle `AbstractModule` / `Module` com `onLoad`, `onEnable`, `onDisable`.
- Dependências obrigatórias, opcionais, versionadas e de plugins.
- Ordem topológica de load/unload, detecção de ciclos e rejeição de exports duplicados.
- Estados explícitos de lifecycle com histórico de falhas e contadores de geração.
- Registro de recursos por módulo com limpeza em ordem reversa.
- Reload SAFE, ISOLATED, atualização via jar pendente e rollback por backup.
- Snapshots de reload com políticas `STRICT` e `BEST_EFFORT`.
- Sem promessa universal de que qualquer código de módulo seja seguro para reload:
  módulos devem liberar recursos e evitar estado estático inseguro.

### API pública

- Módulo Gradle independente `:api`, publicado como
  `net.lazz:lazzengine-api:2.0.0-rc.6`.
- Contratos para módulos, comandos, serviços nativos, SmartInventory e diagnósticos.
- Nenhuma classe de implementação do Core no jar público.
- Consumo `compileOnly`; o servidor fornece a implementação.
- Compatibilidade binária/fonte para consumidores RC3 existentes.

### Serviços nativos

Serviços de database, diagnostics, file, geo, language, log, module, restart,
SmartInventory, task e user. Veja [Catálogo de Serviços](docs/SERVICE_CATALOG.md).

### SmartInventory (RC3)

- `SmartInventoryApi` para criação compatível, providers e controles.
- `SmartInventoryAdvancedApi` aditivo para renderização dinâmica in-place.
- Diff de slots evita reabertura desnecessária e resync completo do inventário.
- Providers interativos com chaves, atualizações em lote de slots/handlers e sessões de
  navegação.
- Modos de refresh: `AUTO`, `IN_PLACE`, `REOPEN`.
- Veja [SmartInventory](docs/SMART_INVENTORY.md).

### Lazz Diagnostics (RC4)

- Serviço nativo de incidentes com agrupamento por fingerprint e contagem de ocorrências.
- Captura automática para módulos, serviços, comandos, tarefas, eventos, providers e logs
  com `Throwable` dentro dos mecanismos gerenciados.
- Registro manual por módulo através de `context.diagnostics`.
- Persistência JSONL, retenção, exportação, relatórios sanitizados e estatísticas.
- Estados de saúde, verificações ativas fora da main thread, alertas in-game e Discord
  Webhooks opcionais.
- Veja [Lazz Diagnostics](docs/DIAGNOSTICS.md) e
  [API de Diagnósticos](docs/DIAGNOSTICS_API.md).

### Administração

- `/lazz modules` / `/lm` para operações de runtime dos módulos.
- `/lazz diagnostics` para incidentes, saúde, Discord e configurações.
- `/vrestart` para reinícios agendados.
- Menus SmartInventory de módulos, serviços, tarefas, restart e diagnósticos.
- Permissões separadas para visualização, gerenciamento, exportação, Discord e configuração.

## Arquitetura

```mermaid
flowchart TB
    Server["Minecraft / Paper"] --> Core["LazzEngine Core"]
    Core --> Bootstrap["Bootstrap, ServiceScanner e Serviços do Core"]
    Core --> Runtime["Runtime de Módulos"]

    subgraph Runtime["Runtime de Módulos"]
        Scanner["Scanner de Descritores"]
        Graph["Grafo de Dependências"]
        Lifecycle["Máquina de Estados do Lifecycle"]
        Loaders["ModuleClassLoader por módulo"]
        Resources["Registro de Recursos"]
        Reload["Reload SAFE / Rollback"]
        Typed["Registro Tipado de Serviços"]
        Shared["Registro de APIs Compartilhadas"]
    end

    Core --> Native["Serviços Nativos"]
    subgraph Native["Serviços Nativos"]
        DB["Database"]
        File["File"]
        Lang["Language"]
        Task["Task"]
        Log["Log"]
        Smart["SmartInventory"]
        User["User"]
        Restart["Restart"]
        ModuleService["Module Service"]
        Diag["Diagnostics"]
        Geo["GeoIP"]
    end

    Native --> API["API Pública: net.lazz.api.*"]
    Runtime --> API
    API -. compileOnly .-> Modules["Módulos Externos"]
    Modules --> Loaders
    Loaders --> ModuleJars["plugins/LazzEngine/modules/*.jar"]

    Admin["Interfaces Administrativas"] --> Commands["Comandos e menus SmartInventory"]
    Commands --> Runtime
    Commands --> Native
```

### Direção das dependências

```text
Módulo externo  --compileOnly-->  lazzengine-api
Módulo externo  --runtime----->  LazzEngine Core (fornecido pelo Paper)
Core            --implementa-->  lazzengine-api
Core            --usa-------->   Paper API, Kotlin, CommandAPI (shaded)
```

Módulos externos **não devem** importar `net.lazz.core.*`. Classes internas do Core não
são contrato público. Módulos que expõem APIs publicam seu próprio artefato e declaram
pacotes exportados; veja [Gerenciamento de Dependências](docs/DEPENDENCY_MANAGEMENT.md).

### Isolamento de class loaders

O loader de um módulo resolve:

1. classes já carregadas;
2. pacotes exportados de dependências declaradas no loader do módulo dono;
3. namespaces pai-primeiro de plataforma/API (`java.*`, `kotlin.*`, `org.bukkit.*`,
   `io.papermc.*`, `net.lazz.api.*`, `net.lazz.core.*`, namespaces shaded do motor);
4. classes do próprio jar do módulo (filho-primeiro);
5. fallback no loader pai.

Dois módulos ativos não podem exportar o mesmo pacote. Problemas de identidade de classe,
`ClassCastException` e linkage são evitados fechando e descarregando dependentes antes da
substituição de um provedor. Veja [Arquitetura de Classloaders](docs/CLASSLOADER_ARCHITECTURE.md).

### Inicialização e unload

1. O Core inicializa file/log e escaneia classes nativas `@Service`.
2. Hooks `@OnLoad` rodam; `@OnEnable` inicia serviços; o module manager descobre e carrega
   módulos em ordem de dependência.
3. `onLoad`/`onEnable` dos módulos rodam na thread principal do Paper com serviços tipados
   e recursos rastreados.
4. Disable/unload encerra callbacks, fecha recursos, remove comandos e serviços, libera
   ownership de APIs compartilhadas e fecha o class loader do módulo.
5. Reload envolve unload/load em validação, quiescência, backup, snapshot de estado,
   verificação e rollback.

Veja [Arquitetura](docs/ARCHITECTURE.md), [Lifecycle de Módulos](docs/MODULE_LIFECYCLE.md)
e [Hot Reload](docs/HOT_RELOAD.md).

## Instalação

**Administradores instalam o Core; desenvolvedores dependem da API.**

Requisitos:

- Java 21
- Paper 1.21.8 ou 1.21.10 (testados), ou Purpur 1.21.10 (testado na RC4)
- Sem suporte a Folia

Baixe a release oficial:

https://github.com/lazzsch/LazzEngine/releases

Coloque o jar do Core em `plugins/`:

```text
plugins/LazzEngine-2.0.0-rc.6.jar
```

Inicie o servidor uma vez. O LazzEngine cria:

```text
plugins/LazzEngine/
|- config.yml
|- database.yml
|- diagnostics.yml
|- restart.yml
|- modules.yml
|- messages/
|- modules/
|  `- <module-id>.jar
|- module-backups/
`- diagnostics/
   |- incidents/
   `- exports/
```

Instale um módulo colocando o jar em `plugins/LazzEngine/modules/` e habilitando em
`modules.yml` ou com `/lazz modules load <id>` e `/lazz modules enable <id>`.

Não instale `core-lib.jar`, `lazzengine-api.jar` ou sources/Javadoc como plugins do
servidor. Eles são artefatos de desenvolvimento.

Veja [Instalação](docs/INSTALLATION.md) para backup, atualização e migração.

## Desenvolvimento de Módulos

Um módulo é um projeto Gradle independente compilado contra a API pública.

```kotlin
plugins {
    kotlin("jvm") version "2.3.20"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.pkg.github.com/lazzsch/LazzEngine") {
        credentials {
            username = providers.gradleProperty("gpr.user")
                .orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
            password = providers.gradleProperty("gpr.key")
                .orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        }
    }
}

dependencies {
    compileOnly("net.lazz:lazzengine-api:2.0.0-rc.6")
    compileOnly("io.papermc.paper:paper-api:1.21.10-R0.1-SNAPSHOT")
    implementation(kotlin("stdlib"))
}

kotlin { jvmToolchain(21) }
```

Descritor `src/main/resources/module-helloworld.yml`:

```yaml
id: helloworld
name: HelloWorld
main: dev.example.helloworld.HelloWorldModule
package: dev.example.helloworld
version: 1.0.0
```

Classe do módulo:

```kotlin
package dev.example.helloworld

import net.lazz.api.command.ModuleCommand
import net.lazz.api.module.AbstractModule
import net.lazz.api.module.ModuleContext

class HelloWorldModule(
    context: ModuleContext
) : AbstractModule(id = "helloworld", context = context) {

    override fun onEnable() {
        registerPermissions("helloworld.use")
        registerCommands(ModuleCommand { registry ->
            registry.command("hello") {
                permission = "helloworld.use"
                executesCtx { ctx ->
                    ctx.sender.sendMessage("Hello from LazzEngine!")
                }
            }
        })
        context.logger.info("HelloWorld enabled")
        context.diagnostics.info("HelloWorld ready", service = "HelloWorld")
    }
}
```

Compile o jar e instale em `plugins/LazzEngine/modules/helloworld.jar`.

Tutorial completo (Kotlin e Java): [Primeiros Passos](docs/GETTING_STARTED.md).

## Serviços Nativos e Contratos Públicos

Acesse contratos nativos por injeção no construtor ou via `ModuleContext`:

```kotlin
val files = context.requireService(net.lazz.api.service.FileServiceApi::class)
val tasks = context.requireService(net.lazz.api.service.TaskServiceApi::class)
```

Para chamadas que podem coincidir com hot reload de um provedor, use lease de geração:

```kotlin
val result = context.withService(SomeModuleApi::class.java) { api ->
    api.query()
}
```

| Serviço | Contrato(s) público(s) | Responsabilidade |
|---|---|---|
| Superfície do motor | `LazzEngine`, `ModuleManager` | Acesso ao Core, busca de serviços, status de módulos |
| Contexto de módulo | `ModuleContext`, `AbstractModule`, `ModuleLogger` | Lifecycle, recursos, comandos e serviços |
| Diagnósticos | `DiagnosticsApi` e `net.lazz.api.diagnostics.*` | Incidentes, saúde, eventos, estatísticas |
| SmartInventory | `SmartInventoryServiceApi`, `SmartInventoryApi`, `SmartInventoryAdvancedApi` | Menus, providers, renderização dinâmica, sessões |
| File | `FileServiceApi`, `FileObjectApi` | Arquivos YAML/JSON de módulos e do motor |
| Task | `TaskServiceApi` | Tarefas sync/async, delays e repetição |
| Language | `LanguageServiceApi` | Traduções JSON, fallback e placeholders |
| User | `UserServiceApi`, `UserApi`, `UserDataProviderApi` | Usuários carregados, idioma, dados por módulo |
| Database | `DatabaseServiceApi`, `DataCollectionApi`, `DataDocumentApi` | Abstração FILE/memória/MongoDB/MySQL |
| Log | `LogServiceApi`, `ModuleLogger` | Logs com prefixo e canais configuráveis |
| GeoIP | `GeoIPServiceApi` | Idioma por país a partir de banco local |
| Restart | `RestartServiceApi` | Estado e configuração de reinícios agendados |
| API de módulo | `ModuleApiKey`, `ModuleApiProvider`, `@ModuleAPI` | Contratos tipados entre módulos |
| Comandos | `CommandRegistry`, `ModuleCommand`, `CommandContext` | Comandos gerenciados de módulo |

Catálogo completo com operações, threading e exemplos:
[Catálogo de Serviços](docs/SERVICE_CATALOG.md).

## SmartInventory (RC3)

SmartInventory é o framework nativo de menus. A RC3 introduziu renderização diferencial
in-place:

```kotlin
val inventory = context.createSmartInventory(
    holderName = "example-menu",
    title = "Example",
    player = player,
    paginated = true,
    rows = 6,
    syncChannels = setOf("example")
)

val advanced = inventory.advanced()
    ?: error("LazzEngine RC.3 or newer is required")

advanced.setInteractiveItemsProvider {
    listOf(
        SmartInventoryEntry("counter", createCounterItem(count)) { event ->
            count++
            advanced.updateItems()
        }
    )
}

advanced.open()
```

- `updateItems()` reavalia providers e aplica diff de slots.
- `updateSlots { slot(...); clear(...) }` agrupa mutações.
- `setHandler`, `removeHandler`, `clearHandlers` alteram comportamento sem tocar itens.
- `refresh(AUTO)` atualiza views compatíveis in-place e reabre somente quando estrutura ou
  título mudam. `IN_PLACE` recusa reabertura; `REOPEN` solicita nova view.
- `session.navigate`, `replace`, `back`, `close` gerenciam histórico de telas.
- Regras de thread principal e slots reservados em
  [SmartInventory](docs/SMART_INVENTORY.md).

## Lazz Diagnostics (RC4)

```kotlin
try {
    renderer.update(hologram)
} catch (failure: Throwable) {
    context.diagnostics.error(
        message = "Failed to update hologram",
        service = "HologramRenderer",
        operation = "updateHologram",
        throwable = failure,
        attributes = mapOf("hologramId" to hologramId)
    )
    throw failure
}
```

Relatório manual de saúde e health check ativo:

```kotlin
context.diagnostics.reportHealth(
    service = "HologramRenderer",
    status = HealthStatus.DEGRADED,
    message = "Packet rendering temporarily unavailable"
)

context.diagnostics.registerHealthCheck(
    id = "renderer-health",
    interval = Duration.ofSeconds(30),
    timeout = Duration.ofSeconds(5)
) {
    if (rendererReady) HealthCheckResult.healthy()
    else HealthCheckResult.degraded("Renderer warming up")
}
```

### Gravidade

| Gravidade | Uso | Discord padrão |
|---|---|---|
| `DEBUG` | Diagnóstico técnico de desenvolvimento | Nunca |
| `INFO` | Informativo / recuperação | Opcional |
| `WARNING` | Degradado, mas ainda operacional | Opcional |
| `ERROR` | Operação falhou | Sim |
| `CRITICAL` | Capacidade essencial ou estabilidade comprometida | Sim |

### Status de incidente

`OPEN`, `ACKNOWLEDGED`, `INVESTIGATING`, `RESOLVED`, `SUPPRESSED`. O status administrativo
é independente da saúde operacional. Resolver um incidente não torna o módulo saudável; um
check saudável não resolve automaticamente o incidente.

### Limites da captura

A captura automática cobre código executado pelos mecanismos gerenciados do LazzEngine:
lifecycle de módulos e serviços, comandos gerenciados, tarefas gerenciadas, callbacks do
event bus, providers SmartInventory e logs de módulo com `Throwable`. Código em thread
própria do módulo, listener Bukkit não gerenciado ou callback de terceiros deve ser
reportado manualmente com `context.diagnostics.error(..., throwable = ex)`.

A persistência é assíncrona, limitada e best-effort: shutdown normal faz flush da fila;
um crash abrupto da JVM pode perder atualizações ainda na memória, e uma linha JSONL final
parcial é ignorada no replay.

Veja [Lazz Diagnostics](docs/DIAGNOSTICS.md),
[API de Diagnósticos](docs/DIAGNOSTICS_API.md) e
[Monitoramento de Saúde](docs/HEALTH_MONITORING.md).

## Integração Discord

Discord é opcional. Incidentes e saúde locais funcionam com `discord.enabled: false`.

1. Crie URLs de webhook no Discord.
2. Exporte-as como variáveis de ambiente (nunca versione URLs reais):

```powershell
$env:LAZZ_DISCORD_CRITICAL_WEBHOOK = "https://discord.com/api/webhooks/..."
$env:LAZZ_DISCORD_ERRORS_WEBHOOK   = "https://discord.com/api/webhooks/..."
$env:LAZZ_DISCORD_WARNINGS_WEBHOOK = "https://discord.com/api/webhooks/..."
```

3. Configure `plugins/LazzEngine/diagnostics.yml` e recarregue:

```yaml
diagnostics:
  discord:
    enabled: true
    username: "LazzEngine Diagnostics"
    message-updates:
      enabled: true
      interval-seconds: 60
    destinations:
      critical:
        enabled: true
        webhook-env: "LAZZ_DISCORD_CRITICAL_WEBHOOK"
        severities: [CRITICAL]
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities: [ERROR]
```

Recursos: múltiplos destinos, filtros por gravidade/módulo/serviço, rate limits, fila
limitada, retries, backoff, HTTP 429, circuit breaker, atualização PATCH opcional da
mensagem original e resumos quando updates não estão disponíveis. `allowed_mentions` fica
vazio por padrão. Veja [Integração Discord](docs/DISCORD_INTEGRATION.md).

## Administração

Comandos do Core:

```text
/lazz modules list|info|load|unload|reload|update|rollback|dependencies|diagnose|reload-plan|health
/lazz diagnostics status|list|view|acknowledge|investigate|resolve|suppress|reopen|export|discord|reload|menu
/vrestart [menu|start|now|reload]
/lm <legacy module aliases>
```

Grupos de permissão:

- `lazzengine.modules`, `module.load`, `module.unload`, `module.enable`,
  `module.disable`, `module.reload`, `module.update`, `module.rollback`, `module.info`,
  `module.services`, `module.all`
- `lazzengine.restart`
- `lazzengine.diagnostics.all`, `.view`, `.logs`, `.details`, `.manage`, `.resolve`,
  `.suppress`, `.export`, `.discord`, `.config`, `.notify`

Veja [Comandos](docs/COMMANDS.md) e [Configuração](docs/CONFIGURATION.md).

## Compatibilidade

| Plataforma | Status |
|---|---|
| Java 21 | Requerido e testado |
| Paper 1.21.8 | Testado (RC4) |
| Paper 1.21.10 | Alvo principal de compilação/teste |
| Purpur 1.21.10 | Testado na homologação local da RC4 |
| Consumidores compilados contra RC3 | Testados na RC4 sem recompilação |
| Folia | Não suportado |

A RC4 é uma **release candidate / pré-release**, não uma versão estável. A compatibilidade
binária da superfície pública é preservada; veja [Compatibilidade](docs/COMPATIBILITY.md).

## Testes e Benchmarks

- **116 testes registrados**, **112 executados** na suíte padrão, **4 opt-in skipped**,
  **0 falhas**.
- Suíte de carga opt-in executada separadamente.
- Cenários de integração Paper 1.21.8 e 1.21.10, Discord HTTP mock local, persistência,
  health checks e hot reload.
- Verificação do artefato público e resolução Maven independente validadas no workflow de
  publicação.

Resultados sintéticos de carga (não são promessas de capacidade de jogadores):

| Cenário | Resultado |
|---|---:|
| 10.000 incidentes distintos | 13.122 ms; p95 1.508 µs |
| 100.000 ocorrências repetidas | 2.969 ms; p95 32 µs; um incidente agrupado |
| 16.000 reports concorrentes de módulos | 223 ms |
| Replay JSONL de 10.000 registros | 151 ms; ~7,64 MB; 0 drops |

Veja [Relatório de Testes](docs/TEST_REPORT.md) e [Benchmarks](docs/BENCHMARKS.md).

## Ecossistema VoxyGames

**VoxyHolograms** é um módulo externo construído sobre o LazzEngine:

- hologramas renderizados com PacketEvents;
- editor interativo e hotbar personalizável;
- menus SmartInventory;
- Language API;
- Diagnostics API e relatórios de saúde;
- API pública de módulo.

VoxyHolograms é desenvolvido e distribuído em projeto próprio e não está embutido neste
repositório. A versão 0.2.0, compilada contra a RC3, foi validada carregando na RC4 sem
recompilação.

Projetos futuros citados em planejamento (não entregues como parte do LazzEngine):
VoxyNPCs, VoxyMobs, VoxyRegions, VoxyDayZ, LazzProxyEngine, infraestrutura distribuída e um
Interactive Editor Service reutilizável. São itens de roadmap, não funcionalidades atuais.

## Roadmap

| Marco | Entregue |
|---|---|
| **RC2** | Distribuição pública `lazzengine-api`, publicação Maven e contratos tipados de serviços nativos |
| **RC3** | Renderização diferencial in-place do SmartInventory, `SmartInventoryAdvancedApi` e sessões |
| **RC4** | Diagnostics nativo, incidentes, health monitoring, alertas in-game e Discord Webhooks |

Planejado/exploratório (sem datas comprometidas):

- Interactive Editor Service e ferramentas reutilizáveis de edição.
- Comunicação distribuída de diagnósticos e integração com proxies.
- Mais observabilidade e métricas.
- Pesquisa opcional de loader estável de API / LIVE_SWAP (não entregue).

## Segurança e Confiabilidade

- Class loaders de módulo isolam dependências privadas; APIs compartilhadas exigem
  exports explícitos.
- Transições de lifecycle são validadas; módulos com falha são isolados e expostos aos
  diagnósticos.
- Reloads validam artefatos, preservam backups e tentam rollback em falha.
- Discord e health checks locais rodam fora da main thread; filas de notificação são
  limitadas.
- Sanitização mascara padrões comuns de credenciais e dados pessoais antes da persistência
  e envio.
- Limitações: sanitização é best-effort; captura automática é limitada aos limites
  gerenciados; escritas pendentes podem ser perdidas em crash abrupto; hot reload depende
  da higiene do módulo; validação gráfica de menus ainda é parcialmente manual.

## Screenshots

Screenshots reais ainda não foram versionadas. A lista planejada e os nomes de arquivo
esperados estão em [docs/assets/README.md](docs/assets/README.md). Nenhuma imagem de
placeholder ou quebrada é incorporada ao README.

## Contribuição e Suporte

- Reporte bugs e solicite recursos pelo tracker de issues:
  https://github.com/lazzsch/LazzEngine/issues
- Inclua versão do LazzEngine, versão de Paper/Purpur, versão do Java, versões dos módulos
  e logs sanitizados. Nunca anexe webhooks reais, tokens, senhas ou dados privados de
  jogadores.
- Use os guias de desenvolvimento ao publicar módulos externos.
- Nenhum endereço privado de contato é publicado aqui.
- **Licença:** não existe arquivo de licença no repositório atualmente; não presuma licença
  ou direito de redistribuição. Este documento não altera o licenciamento.

## Documentação

| Documento | Descrição |
|---|---|
| [Instalação](docs/INSTALLATION.md) | Requisitos, tipos de artefato, instalação, atualização e backup |
| [Primeiros Passos](docs/GETTING_STARTED.md) | Tutorial completo de módulo externo (Kotlin + Java) |
| [Arquitetura](docs/ARCHITECTURE.md) | Runtime, serviços, módulos, concorrência e regras de memória |
| [Catálogo de Serviços](docs/SERVICE_CATALOG.md) | Todos os contratos públicos e operações |
| [Desenvolvimento de Módulos](docs/MODULE_DEVELOPMENT.md) | Projeto, injeção, recursos e lifecycle |
| [Lifecycle de Módulos](docs/MODULE_LIFECYCLE.md) | Estados, callbacks, reload, rollback e limpeza |
| [Gerenciamento de Dependências](docs/DEPENDENCY_MANAGEMENT.md) | Descritores, versões, grafo, exports e plugins |
| [Arquitetura de Classloaders](docs/CLASSLOADER_ARCHITECTURE.md) | Ordem de resolução, compartilhamento de API e gerações |
| [Hot Reload](docs/HOT_RELOAD.md) | Planos SAFE/ISOLATED, atualização e rollback |
| [SmartInventory](docs/SMART_INVENTORY.md) | Menus dinâmicos, providers, sessões e modos de refresh |
| [Migração SmartInventory](docs/SMART_INVENTORY_MIGRATION.md) | Migração de workarounds de refresh |
| [Language API](docs/LANGUAGE_API.md) | Traduções JSON, fallback e placeholders |
| [Task API](docs/TASK_API.md) | Tarefas sync/async, delays, períodos e cancelamento |
| [File API](docs/FILE_API.md) | Arquivos YAML/JSON, defaults, reload e save |
| [Diagnostics](docs/DIAGNOSTICS.md) | Incidentes, persistência, alertas e central administrativa |
| [API de Diagnósticos](docs/DIAGNOSTICS_API.md) | Contratos Kotlin/Java, eventos e ownership |
| [Monitoramento de Saúde](docs/HEALTH_MONITORING.md) | Estados, checks, timeouts e recuperação |
| [Integração Discord](docs/DISCORD_INTEGRATION.md) | Webhooks, roteamento, retries e updates |
| [Configuração](docs/CONFIGURATION.md) | Arquivos de configuração e identidade do servidor |
| [Comandos](docs/COMMANDS.md) | Referência de comandos e permissões |
| [Compatibilidade](docs/COMPATIBILITY.md) | Versões testadas e política de release candidate |
| [Build e Publicação](docs/BUILD_AND_RELEASE.md) | Gradle, workflows, tags, packages e checksums |
| [Artefato de API](docs/API_ARTIFACT.md) | Dependência Maven, credenciais e publicação |
| [Publicação da API](docs/API_PUBLISHING.md) | Workflow de mantenedor e caches |
| [Notas da RC4](docs/RC4_RELEASE.md) | Escopo e compatibilidade da pré-release RC4 publicada |
| [Troubleshooting](docs/TROUBLESHOOTING.md) | Falhas comuns e diagnóstico |
| [Relatório de Testes](docs/TEST_REPORT.md) | Inventário e evidências de testes |
| [Benchmarks](docs/BENCHMARKS.md) | Resultados medidos de planner, reload e diagnostics |
| [Changelog](CHANGELOG.md) | Histórico de versões |
