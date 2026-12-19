<script setup lang="ts">
import { useId } from 'vue'
defineProps<{ orb?: boolean }>()
const id = useId()
const wave = (i:number) => {
  const t=i/40
  return `M-20 ${185+130*t} C220 ${65+150*t} 332 ${434-210*t} 572 ${297-38*t} S920 ${35+310*t} 1220 ${180+18*t}`
}
</script>

<template>
  <svg v-if="orb" class="flow-orb" viewBox="0 0 200 200" aria-hidden="true">
    <defs>
      <radialGradient :id="id+'sky'" cx=".32" cy=".17" r=".92">
        <stop stop-color="#f4fbff"/><stop offset=".23" stop-color="#91f6ff"/>
        <stop offset=".51" stop-color="#54a3ff"/><stop offset=".78" stop-color="#644bea"/>
        <stop offset=".94" stop-color="#bb9eff"/><stop offset="1" stop-color="#fff"/>
      </radialGradient>
      <linearGradient :id="id+'ribbon'" x2=".28" y2="1">
        <stop stop-color="#fcffff"/><stop offset=".3" stop-color="#91feec"/><stop offset=".73" stop-color="#446eff"/>
        <stop offset="1" stop-color="#732bda"/>
      </linearGradient>
      <linearGradient :id="id+'light'" x1="0" x2="1" y1=".4" y2=".6">
        <stop stop-color="#f5bcff"/><stop offset=".6" stop-color="#fff"/><stop offset="1" stop-color="#62f0ff"/>
      </linearGradient>
      <clipPath :id="id+'circle'"><circle cx="100" cy="100" r="76"/></clipPath>
    </defs>
    <circle cx="100" cy="100" r="78" :fill="'url(#'+id+'sky)'" stroke="white" stroke-width="1.5"/>
    <g :clip-path="'url(#'+id+'circle)'">
      <g class="drift">
        <path d="M0 38 Q62 4 99 95 T205 73 L210 202H0Z" :fill="'url(#'+id+'ribbon)'"/>
        <path d="M-3 135 C78 202 98 10 192 57 L210 190H0Z" :fill="'url(#'+id+'ribbon)'" opacity=".78"/>
        <path d="M-3 114 C42 198 127 49 199 131 L207 211H0Z" fill="#4730d5" opacity=".4"/>
        <g fill="none" :stroke="'url(#'+id+'light)'">
          <path v-for="i in 38" :key="i" :d="`M0 ${36+i*2.8} C65 ${-30+i*6.7} 106 ${229-i*5} 205 ${83+i*1.4}`" stroke-width=".85" opacity=".52"/>
          <path v-for="i in 25" :key="'b'+i" :d="`M-5 ${114-i} C82 ${250-i*2} 114 ${-10+i*3} 206 ${90-i}`" stroke-width="1" opacity=".7"/>
          <ellipse cx="100" cy="100" rx="70" ry="74" stroke-width="4" opacity=".42"/>
        </g>
      </g>
      <path d="M41 75Q84 -5 153 59Q140 33 97 26T41 75" fill="#fff" opacity=".52"/>
    </g>
    <g fill="currentColor">
      <path v-for="(xy,i) in ['18 60','173 39','177 148','35 168']" :key="xy"
        :transform="'translate('+xy+') scale('+(i%2?1:.6)+')'" d="M0 -9Q1 0 8 0Q0 1 0 9Q-1 0 -8 0Q0 -1 0 -9"/>
    </g>
  </svg>
  <svg v-else class="tide-mesh" aria-hidden="true" viewBox="0 0 1200 450" preserveAspectRatio="none">
    <defs>
      <linearGradient :id="id+'sea'">
        <stop stop-color="#39cfd3"/><stop offset=".36" stop-color="#539fff" stop-opacity=".2"/>
        <stop offset=".64" stop-color="#b098ff" stop-opacity=".2"/><stop offset="1" stop-color="#a172f8"/>
      </linearGradient>
    </defs>
    <g fill="none" :stroke="'url(#'+id+'sea)'" stroke-width=".85">
      <path v-for="n in 41" :key="n" :d="wave(n-1)" />
    </g>
  </svg>
</template>

<style scoped>
.flow-orb {width:clamp(104px,18vh,174px);color:var(--spark);filter:drop-shadow(0 14px 22px #537fff47)}
.tide-mesh {position:absolute;pointer-events:none;top:0;left:0;width:100%;height:74%;opacity:.61}
.drift {transform-origin:100px 100px}
html:not(.still) .drift {animation:orbit 16s linear infinite}
html:not(.still) .flow-orb {animation:float-up 5s ease-in-out infinite alternate}
html:not(.still) .tide-mesh {animation:swell 8s ease-in-out infinite alternate}
@keyframes orbit {to {transform:rotate(360deg)}}
@keyframes float-up {to {transform:translateY(-6px)}}
@keyframes swell {to {transform:translateY(14px) scaleY(1.1)}}
</style>
