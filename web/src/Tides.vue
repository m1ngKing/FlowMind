<template>
  <svg class="tides" viewBox="0 0 960 120" preserveAspectRatio="none" aria-hidden="true">
    <g fill="none" stroke="currentColor" stroke-width="1">
      <path
        v-for="n in 23"
        :key="n"
        :d="`M 0 ${n * 5 + 80} C 310 ${n * 5 - 45} 392 ${320 - n * 9} 582 ${92 - n * 3} S 827 ${n * 7 + 50} 1120 ${-147 + n * 9}`"
      />
    </g>
    <path fill="currentColor" opacity=".2" d="M0 100Q188 32 330 82T610 72T1050 54V130H0Z" />
    <g fill="white">
      <path
        v-for="(v, i) in ['522 33', '757 78', '670 92', '447 74', '860 22']"
        :key="i"
        :transform="'translate(' + v + ') scale(' + (i % 2 ? 0.7 : 1) + ')'"
        d="M0 -9Q1 -1 8 0Q1 1 0 9Q-1 1 -8 0Q-1 -1 0 -9"
      />
    </g>
  </svg>
</template>
<style scoped>
.tides {
  pointer-events: none;
  z-index: -1;
  position: absolute;
  inset: -2% 0;
  width: 106%;
  height: 105%;
  color: #00988773;
  mask-image: linear-gradient(90deg, transparent 7%, #000 74%);
  transition: transform 1s ease;
}
.night .tides {
  color: #a4e2ff6e;
}
html:not(.still) .page-title:is(:hover, :focus-within) .tides {
  transform: translateX(-4%);
}
</style>
