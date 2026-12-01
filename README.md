# Minecraft plugins (Paper 1.21.4+)

- **Accessories** — носимые аксессуары (шапки и т.д.) через ItemDisplay. Настройка в `Accessories/src/main/resources/config.yml`.
- **Minimap** — миникарта в левой руке, включается клавишей F или `/minimap`.
- **AccessoriesResourcePack** — ресурспак с шапками для Accessories.

## Сборка

Jar-файлы собирает GitHub Actions: вкладка **Actions** → последний запуск → раздел **Artifacts**.

Локально (нужна Java 21 и Maven):

```
mvn -B package --file Accessories/pom.xml
mvn -B package --file Minimap/pom.xml
```
