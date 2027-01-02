# Profile Tools

[![GitHub stars](https://img.shields.io/github/stars/Android-Mods-Tools/ProfileTools?style=flat-square&color=e0a500)](https://github.com/Android-Mods-Tools/ProfileTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/Android-Mods-Tools/ProfileTools/total?style=flat-square&color=007ec6)](https://github.com/Android-Mods-Tools/ProfileTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/Android-Mods-Tools/ProfileTools?style=flat-square&color=2da44e)](https://github.com/Android-Mods-Tools/ProfileTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · Português (Brasil) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Em dispositivos nos quais o Dhizuku é o Device Owner do usuário principal, o Profile Tools permite remover restrições para criar perfil de trabalho (Island ou Shelter), espaço privado e usuários adicionais.

É necessário um dispositivo `arm64-v8a` com Android 15 (API 35) ou superior e acesso root. Você pode instalar ou atualizar o Profile Tools usando o APK assinado em [GitHub Releases](https://github.com/Android-Mods-Tools/ProfileTools/releases) ou pelo [Android Mods Manager](https://github.com/Android-Mods-Tools/AndroidModsManager).

## Pasta Segura da Samsung

Em aparelhos Samsung, o Profile Tools mostra Pasta Segura no lugar do Espaço privado. Ative o Profile Tools no Vector e inclua **Pasta Segura** no escopo. Toque em **Permitir**; o processo da Pasta Segura será reiniciado. Depois, abra a Pasta Segura e conclua a configuração. O status **Pasta Segura criada** confirma que ela existe no aparelho. Mantenha uma cópia de segurança dos dados.

## Como usar

**Não armazene dados importantes no Espaço privado.** Se o Android reaplicar a restrição logo no início da inicialização, o Espaço privado e seus dados podem ser apagados antes que o acesso root fique disponível. Para proteger esses dados, a opção **Restaurar** fica indisponível para o Espaço privado enquanto ele existir.

1. Abra o app no usuário principal e conceda acesso root.
2. Toque em **Permitir** nos itens que deseja ativar.
3. Crie um perfil de trabalho no Island ou Shelter e crie o Espaço privado ou usuários adicionais nas Configurações do Android.

Alguns fabricantes também desativam o Espaço privado no firmware. Se o app detectar essa restrição, ative o Profile Tools em uma versão do Vector compatível com a libxposed API 102 e adicione **Sistema Android** ao escopo. Na primeira configuração, a alteração entra em vigor após o Vector carregar o módulo.

O app verifica o status ao abrir e sempre que você retorna à tela. Se o acesso root ainda não estiver disponível após uma reinicialização, o app tenta novamente em intervalos apenas os itens permitidos anteriormente.

## Cache de análise do sistema e proteção contra falhas

Dispositivos que precisam da substituição de firmware usam uma análise em cache do `services.jar`. Se o cache estiver ausente ou desatualizado quando o Vector se conectar, o app executa o DexKit em seu próprio processo. O alvo de hook do Espaço privado é salvo em cache persistente por build do sistema e versão do módulo, sendo compartilhado com o `system_server`. Após uma atualização do sistema, abra o app uma vez para atualizar o cache.

Falhas repetidas na inicialização do `system_server` pausam o hook automaticamente. A seção **Proteção contra falhas** exibe a tentativa atual de verificação de estabilidade na inicialização ou se o hook foi pausado, identificando também registros ausentes, ilegíveis ou inválidos. A recarga rápida é adiada durante a verificação de estabilidade na inicialização, que dura de 15 a 50 segundos.

Enquanto estiver conectado ao Vector, toque em **Redefinir proteção contra falhas** para remover o bloqueio sem precisar de acesso root. O hook volta a ser executado no próximo início do `system_server` ou na próxima recarga rápida. Atualizar o módulo ou a build do sistema também remove o bloqueio automaticamente.

## Idiomas suportados

O app oferece suporte a 10 idiomas:

- English / 日本語 / 한국어 / 简体中文 / 繁體中文 / Русский / Português (Brasil) / Bahasa Indonesia / Türkçe / Español

Há suporte à configuração de idioma por aplicativo do Android 13+ (`locales_config.xml`), permitindo escolher o idioma de exibição individualmente nas Configurações do Android.

## Compilação e licença

Configuração de compilação: `minSdk` 35, `targetSdk` 36, `compileSdk` 37.2. Com JDK 21, Android SDK 37.2 e Build Tools 37.0.0, execute `./gradlew :app:assembleDebug :app:lintDebug`. Consulte as [instruções de lançamento](releasing.md) para gerar um APK assinado.

O APK de lançamento suporta apenas `arm64-v8a` e inclui somente os 10 idiomas suportados. A redução de código e recursos com R8 e a remoção de metadados desnecessários diminuem o tamanho do APK. As bibliotecas JNI são armazenadas sem compressão para carregamento direto a partir do APK.

O Profile Tools é distribuído sob a [MIT License](../LICENSE). O app usa Material 3 e aplica automaticamente o Dynamic Color em dispositivos compatíveis. Toque em **Licenças de código aberto** para visualizar as licenças do app e das bibliotecas em tela cheia e copiar o texto.

### Galaxy Store desapareceu no Samsung

No One UI 8.5 ou posterior, o ícone da Galaxy Store pode ficar oculto após definir um Device Owner. Adicione **Android System** ao escopo do Profile Tools no Vector e recarregue o módulo. Depois toque em **Mostrar Galaxy Store** no Profile Tools e confirme o status. Esta opção cuida do ícone de inicialização; o Knox pode impor restrições separadas dentro do app.

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
