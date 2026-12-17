# Código da versão Duas Telas (v20.2)

Estes arquivos são a parte do APK Duas Telas do Pokémon Cerrado que desenha o mundo em 3D (voxel) na tela de cima e os painéis da tela de baixo.

## Créditos e licença

O mundo em 3D e os recursos da segunda tela foram adaptados do projeto **Emerald 3DS, de Zallax e colaboradores**: https://github.com/ZallaxDev/emerald-3ds

O Emerald 3DS é distribuído sob a licença Creative Commons Atribuição-NãoComercial-CompartilhaIgual 4.0 (CC BY-NC-SA 4.0): https://creativecommons.org/licenses/by-nc-sa/4.0/deed.pt-br

Por ser obra derivada, o código desta pasta segue a mesma licença. O código foi reescrito em Java para Android (o original é para Nintendo 3DS) e alterado para o Pokémon Cerrado. Uso não comercial, com os mesmos créditos.

## Arquivos

- `VoxGpu.java` e `VoxMap.java`: mundo em 3D (leitura do mapa da ROM, malha de voxels e desenho em OpenGL ES).
- `Skin.java`, `SkinArea.java`, `SkinMapa.java`, `SkinKb.java`, `SkinTap.java`, `SkinFollow.java` e `AreaMons.java`: painéis da tela de baixo (equipe, Pokédex, mapa, Pokémon da área, teclado de toque).
- `KCmp.java`, `patch6.py` e `patch7.py`: correções aplicadas ao aplicativo.
- `vox_build.py`: gera os mapas em 3D a partir da ROM.

Pokémon e seus personagens pertencem à Nintendo, Game Freak, Creatures e The Pokémon Company. Projeto de fãs, sem fins lucrativos.
