# CI/CD

Todo corre en GitHub Actions. Los workflows viven en `.github/workflows/`.

## Qué corre y cuándo

| Workflow | Cuándo | Qué hace |
|---|---|---|
| `ci.yml` → `verificar` | Cada pull request y cada push a `main` | `./mvnw verify`: unitarias, ArchUnit e integración con Testcontainers. Sube los reportes de pruebas. |
| `ci.yml` → `guardia-flyway` | Pull request | Falla si el PR modifica, borra o renombra una migración existente (docs/05). Solo se permiten migraciones nuevas. |
| `ci.yml` → `secretos` | Pull request y `main` | gitleaks sobre todo el historial. |
| `ci.yml` → `dependencias` | Pull request | Revisión de dependencias con vulnerabilidades altas. |
| `codeql.yml` | Pull request, `main` y cada lunes | Análisis estático de Java. |
| `release.yml` | Al subir una etiqueta `vX.Y.Z` | Verifica, construye la imagen con buildpacks de Spring Boot, la publica en GHCR y crea el release con el JAR. |
| `dependabot.yml` | Semanal | PRs de dependencias de Maven y de Actions, y mensual de la imagen de PostgreSQL. |

## Configuración en GitHub (una sola vez)

1. En *Settings → Branches*, proteger `main`: exigir pull request y que pasen `Compilar y probar`, `Migraciones de Flyway intactas` y `Búsqueda de secretos`.
2. En *Settings → Actions → General*, permisos del `GITHUB_TOKEN` en "solo lectura" por defecto (cada workflow pide lo que necesita).
3. Si el repositorio es **privado** y no tiene GitHub Advanced Security, borrar el job `dependencias` y el workflow `codeql.yml`: no funcionan sin ella.
4. Si el repositorio pertenece a una organización, gitleaks pide la variable `GITLEAKS_LICENSE`.
5. El `wrapper` (`mvnw`) se ejecuta con `chmod +x` dentro del workflow, así que no importa que se haya versionado desde Windows.

## Transición de las pruebas

Hoy el `@SpringBootTest` de contexto usa una base en `localhost:5435`. Mientras eso siga así, `ci.yml` levanta un PostgreSQL como servicio en ese puerto. Cuando la prueba pase a Testcontainers (`*IT`), se borra el bloque `services` y la variable `DB_CLAVE` del job `verificar`. Ver docs/06.

## Cobertura

JaCoCo genera el reporte en `target/site/jacoco`. No hay umbral todavía: la cobertura actual es baja y un umbral global solo haría fallar el CI sin proteger nada. Primer umbral recomendado, solo para las calculadoras (`CalculadoraVenta`, `CalculadoraCostoPromedio`), porque es donde un error cuesta dinero.

## Decisiones pendientes del pipeline

- **Dónde corre el sistema.** ¿Servidor en la tienda o nube? Sin esa respuesta no se puede escribir el despliegue (staging y producción). Si es un servidor local, el despliegue es un script que descarga la imagen del release y reinicia; si es nube, depende del proveedor. Además: ¿se puede vender si se cae el internet?
- **Entorno de staging** con una copia anonimizada de producción, donde Flyway corre primero.
- **Respaldos (RNF-06).** `pg_dump` diario no basta sin una copia fuera del servidor, cifrada, y una prueba periódica de restauración.
- **Cambios destructivos de esquema.** Flyway solo avanza: para quitar o renombrar columnas usar dos migraciones (agregar y migrar, luego quitar) para poder volver a una versión anterior de la aplicación sin revertir la base.
