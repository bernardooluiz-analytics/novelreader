# Novel Reader

Leitor Android para acompanhar capítulos em inglês ou português, com narração, destaque da frase e controles de mídia.

## Instalação
Quando disponível, o arquivo assinado **NovelReader.apk** fica em [Releases](https://github.com/bernardooluiz-analytics/novelreader/releases/latest). Para atualizar, use a mesma assinatura. A distribuição depende da configuração inicial da assinatura pelo proprietário.

## Privacidade
O tradutor local usa ML Kit. O Gemini é opcional e recebe o texto do capítulo após ativação por site. O mecanismo de voz escolhido pode usar a rede. O leitor consulta as versões públicas no GitHub. Não inclua chaves, capítulos ou dados pessoais nos commits.

## Desenvolvimento
Use JDK 17, Gradle 9.1.0 e Android SDK 35 com Build Tools 36.0.0. Execute `gradle :app:assembleDebug` para testes locais. Para publicar, aumente versionCode e versionName no app/build.gradle. Revise as alterações antes de integrá-las à main.
