<template>
  <main id="main-content" class="ly-game-player-layout" tabindex="-1"><slot /></main>
</template>
<style>
.ly-game-player-layout {
  position: fixed;
  inset: 0;
  width: 100vw;
  height: 100dvh;
  overflow: hidden;
  background: #070a0f;
  color: var(--ly-text-on-brand);
}
</style>
