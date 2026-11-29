# ALVES OBD2 PRO

Aplicativo Android nativo para comunicação com adaptadores ELM327 Bluetooth clássico (SPP/RFCOMM).

## Veículo de teste
Volkswagen Polo 2018 1.6 MSI.

## Compilar
O GitHub Actions executa a compilação ao receber um push em `main` ou manualmente em Actions > Build ALVES OBD2 PRO APK > Run workflow. O APK debug é publicado como artefato `ALVES-OBD2-PRO-debug`.

## Instalação e teste
1. Pareie o adaptador ELM327 nas configurações Bluetooth do Android (nome comum: OBDII).
2. Conecte o adaptador à tomada OBD2 e coloque a ignição em ON.
3. Abra o aplicativo e conceda permissões Bluetooth.
4. Toque em Scanner — conectar ao OBDII.
5. Toque em Iniciar leituras reais ou Ler falhas DTC.

## Limitações
- Requer adaptador compatível com Bluetooth clássico SPP/RFCOMM; adaptadores BLE/Wi-Fi usam outra implementação.
- A leitura genérica OBD-II normalmente cobre dados do módulo do motor. ABS, airbag, câmbio e funções específicas VW não são garantidos.
- O app não apaga falhas. Salve os códigos e investigue a causa antes de qualquer reparo.
- Leituras dependem da ECU, do protocolo e da qualidade do adaptador. Valores ausentes aparecem como --; não são simulados.
- Use o aplicativo com o veículo parado, em local ventilado. Não manuseie o celular enquanto dirige.

## Estado
Implementação inicial. A compilação e a comunicação precisam ser validadas em aparelho real.
