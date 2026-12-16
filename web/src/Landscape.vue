<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { night, still } from './scenery'

defineProps<{ full?: boolean }>()
const scene = ref<HTMLDivElement>()
// Repeatable ripples and stars. Only whole layers move, never individual flecks.
let seed = 407
const random = () => (seed = (seed * 16807) % 2147483647) / 2147483647
const stars = Array.from({ length: 92 }, () => [
  random() * 1200,
  random() * 335 - 95,
  0.45 + random() * 1.15,
])
const ripples = Array.from({ length: 158 }, () => {
  const y = random()
  return [random() * 1180, 242 + y * 185, 3 + random() * 54, 0.4 + y * 1.6, 0.09 + random() * 0.42]
})
const gleam = Array.from({ length: 60 }, (_, i) => {
  const y = i / 60
  return [
    662 + (random() - 0.5) * (65 + y * 134),
    243 + y * 176,
    random() * 47 + 5,
    random() * 1.9 + 0.6,
  ]
})
let surface: HTMLElement | null = null
let frame = 0
function track(event: PointerEvent) {
  if (still.value || event.pointerType !== 'mouse' || frame) return
  frame = requestAnimationFrame(() => {
    frame = 0
    if (!surface || !scene.value) return
    const box = surface.getBoundingClientRect()
    scene.value.style.setProperty('--drift', ((event.clientX - box.left) / box.width - 0.5) * 18 + 'px')
    scene.value.style.setProperty('--lift', ((event.clientY - box.top) / box.height - 0.5) * 9 + 'px')
  })
}
function reset() {
  cancelAnimationFrame(frame)
  frame = 0
  scene.value?.style.removeProperty('--drift')
  scene.value?.style.removeProperty('--lift')
}
onMounted(() => {
  surface = scene.value!.parentElement
  surface?.addEventListener('pointermove', track)
  surface?.addEventListener('pointerleave', reset)
})
onBeforeUnmount(() => {
  reset()
  surface?.removeEventListener('pointermove', track)
  surface?.removeEventListener('pointerleave', reset)
})
</script>
<template>
  <div ref="scene" class="coast" :class="{ panorama: full }" aria-hidden="true">
    <svg
      class="vista"
      :viewBox="full ? '450 -78 750 478' : '0 0 1200 400'"
      :preserveAspectRatio="full ? 'xMaxYMid slice' : 'xMaxYMax meet'"
      xmlns="http://www.w3.org/2000/svg"
    >
      <defs>
        <linearGradient id="fm-sky" x2="0" y2="1">
          <stop :stop-color="night ? '#0d1d46' : '#68c4ed'" />
          <stop offset=".6" :stop-color="night ? '#314886' : '#bfeae7'" />
          <stop offset="1" :stop-color="night ? '#c47b9a' : '#ffe4ab'" />
        </linearGradient>
        <linearGradient id="fm-water" x2="0" y2="1">
          <stop :stop-color="night ? '#8170ac' : '#7edbce'" />
          <stop offset=".45" :stop-color="night ? '#275383' : '#18abb2'" />
          <stop offset="1" :stop-color="night ? '#11335f' : '#086d8d'" />
        </linearGradient>
        <radialGradient id="fm-halo">
          <stop :stop-color="night ? '#c1e7ff' : '#ffda81'" stop-opacity=".88" />
          <stop offset="1" :stop-color="night ? '#b4e2ff' : '#fff2b8'" stop-opacity="0" />
        </radialGradient>
        <linearGradient id="fm-cliff" x2="0.3" y2="1">
          <stop stop-color="#396979" />
          <stop offset="1" stop-color="#0e3f54" />
        </linearGradient>
        <linearGradient id="fm-turf" x2=".3" y2="1">
          <stop stop-color="#ffd479" />
          <stop offset=".32" stop-color="#c8ce69" />
          <stop offset="1" stop-color="#469678" />
        </linearGradient>
        <linearGradient id="fm-beam">
          <stop stop-color="#fffade" stop-opacity="0" />
          <stop offset="1" stop-color="#fff9ba" stop-opacity=".86" />
        </linearGradient>
        <path id="fm-gull" d="M-16 -4 Q-5 -5 0 0 Q6 -9 17 -9 Q6 -5 1 4 L-1 4 Q-7 -2 -16 -4Z" />
        <g id="fm-pine">
          <path
            fill="#15556a"
            d="M-2 0L-2 -17Q-13 -13 -11 -41Q-9 -78 0 -103Q8 -92 10 -46Q16 -13 2 -17L2 0Z"
          />
          <path fill="#2a887c" d="M0 -103Q-10 -72 -11 -41L-9 -46Q-11 -17 -4 -24L-1 -61L-5 -54Z" />
        </g>
        <g id="fm-yacht">
          <path d="M0 -58V-4" stroke="#244357" stroke-width="1.5" />
          <path d="M-2 -56L-2 -10L-29 -10Q-19 -19 -2 -56Z" fill="#fffdf0" />
          <path d="M-2 -56L-2 -10H-7Z" fill="#dfe5e2" />
          <path d="M3 -48L22 -11H3Z" fill="#fe8457" />
          <path d="M-32 -7L27 -7L19 0H-22Z" fill="#184a60" />
          <path d="M-20 -4H21L16 -2H-17Z" fill="#ffb478" />
          <path
            d="M-25 4H23M-13 8H12M-7 14H18M-16 18H-2"
            stroke="#fff4d8"
            opacity=".56"
            stroke-width="2"
          />
        </g>
      </defs>
      <rect x="-40" y="-120" width="1300" height="365" fill="url(#fm-sky)" />
      <circle cx="684" cy="149" r="205" fill="url(#fm-halo)" :opacity="night ? 0.37 : 1" />
      <g v-if="night" fill="#fff8d9" class="starlight">
        <circle v-for="([x, y, r], i) in stars" :key="i" :cx="x" :cy="y" :r="r" />
        <path
          v-for="(v, i) in ['520 31', '794 60', '1077 30', '872 -27', '706 15', '1139 119']"
          :key="'s' + i"
          :transform="'translate(' + v + ')'"
          d="M0 -7L1 -1L6 0L1 1L0 7L-1 1L-6 0L-1 -1Z"
        />
      </g>
      <circle cx="684" :cy="night ? 100 : 149" :r="night ? 39 : 59" fill="#fffbe3" />
      <g class="clouds" :opacity="night ? 0.24 : 0.95">
        <path
          fill="#fffdf0"
          d="M285 127 Q303 112 336 113 Q352 93 378 97 C405 62 472 70 485 97 Q538 90 552 118 Q605 116 637 131L463 134Z M740 81 Q758 73 783 74 C786 55 823 50 833 66 Q864 60 872 76L911 81Z M940 157Q978 140 996 140Q1005 116 1038 117Q1058 90 1096 102Q1137 50 1201 74L1260 160Z"
        />
        <path
          fill="#ffdfb7"
          d="M327 127Q351 120 380 119Q393 98 428 111Q458 101 473 119L550 127Z M1023 144Q1047 126 1073 133Q1096 105 1134 116Q1153 95 1182 104L1240 146Z"
        />
        <path
          fill="#fffceb"
          d="M441 146Q512 135 596 144L581 148Z M716 162Q776 149 864 161Z M902 26Q1006 21 1020 26Z M489 16Q520 10 550 11 Q562 -7 591 -3 Q602 -15 634 -7Q648 -6 659 8L714 17Z M1035 -18Q1080 -29 1100 -24Q1127 -61 1189 -30L1250 -18Z"
        />
      </g>
      <g class="far">
        <path
          fill="var(--far)"
          d="M-22 241L298 154L430 213L516 164L548 176L589 156L645 198L686 209L747 188L792 149L862 187L953 146L1074 191L1193 136L1234 174V252H-22Z"
        />
        <path
          fill="var(--mid)"
          d="M-20 176L235 112L412 162L466 190L526 184L582 214L627 219L656 244L705 227L757 222L805 179L852 201L998 165L1118 213L1236 149V248H-20Z"
        />
        <path
          fill="var(--near)"
          d="M-44 132L265 144L398 206L476 199L525 229L603 240L613 244H-24Z M788 242L861 212L988 218L1215 170V252Z"
        />
      </g>
      <g class="gulls" :fill="night ? '#d1e5f9' : '#225467'">
        <use href="#fm-gull" transform="translate(574 72) rotate(12) scale(.93)" />
        <use href="#fm-gull" transform="translate(614 51) rotate(-13) scale(.62)" />
        <use href="#fm-gull" transform="translate(546 52) rotate(-20) scale(.38)" />
        <use href="#fm-gull" transform="translate(820 115) scale(.54)" />
      </g>
      <rect x="-20" y="242" width="1260" height="181" fill="url(#fm-water)" />
      <g fill="#dcffff">
        <rect
          v-for="([x, y, w, h, o], i) in ripples"
          :key="i"
          :x="x"
          :y="y"
          :width="w"
          :height="h"
          :opacity="o"
          rx="2"
        />
      </g>
      <g class="sun-path" :fill="night ? '#d1dbff' : '#fff1b5'">
        <rect v-for="([x, y, w, h], i) in gleam" :key="i" :x="x" :y="y" :width="w" :height="h" rx="2" />
      </g>
      <g class="sail"><use href="#fm-yacht" transform="translate(611 309) scale(1.08)" /></g>
      <g class="sail distant"><use href="#fm-yacht" transform="translate(764 268) scale(.44)" /></g>
      <g class="headland">
        <g class="beacon">
          <use href="#fm-pine" transform="translate(1090 218) scale(.98 1.2)" />
          <use href="#fm-pine" transform="translate(1114 214) scale(1.15 1.61)" />
          <use href="#fm-pine" transform="translate(1137 210) scale(.8 1)" />
          <use href="#fm-pine" transform="translate(1065 224) scale(.73 .8)" />
          <!-- The keeper's cottage -->
          <path fill="#fff2cf" d="M967 188H1055V229H967Z" />
          <path fill="#efa15d" d="M944 191L971 161H1042L1067 192Z" />
          <path fill="#c44d40" d="M981 192L995 161H1042L1067 192Z" />
          <path fill="#c9bdb5" d="M1012 192L1035 166L1058 192V228H1012Z" />
          <path d="M1007 191L1035 162L1063 192" fill="none" stroke="#583f46" stroke-width="4" />
          <path d="M1029 225V201H1040V225M987 199H998V211H987Z" fill="#244754" />
          <path fill="var(--lamp)" d="M990 201H996V209H990Z M1032 184H1038V190H1032Z" />
          <!-- Enamel panels, sunlit side and ironwork -->
          <path fill="#183c51" d="M945 46V19H948V46Z" />
          <circle cx="946.5" cy="19" r="3" fill="#ee6344" />
          <path fill="#ef6940" d="M946 23L975 46H917Z" />
          <path fill="#ae3f37" d="M946 23L975 46H954Z" />
          <path fill="#1b4352" d="M918 45H975V50H967V81H925V50H918Z" />
          <path fill="var(--lamp)" d="M928 51H937V75H928Z M940 51H954V75H940Z M957 51H964V75H957Z" />
          <path fill="#fff4da" d="M927 90H966L982 222L910 225Z" />
          <path fill="#ed6041" d="M923 122H970L974 153H919Z M916 182H977L982 217H911Z" />
          <path fill="#153c60" opacity=".24" d="M949 90H966L982 222H951Z" />
          <path fill="#fff" opacity=".4" d="M930 91H936L928 217H918Z" />
          <path
            fill="#1a4050"
            d="M911 79H982V85L968 94H924L911 85Z M937 107H944V119H937Z M935 161H944V176H935Z M932 219V204Q940 194 948 204V219Z"
          />
          <path
            fill="none"
            stroke="#183f50"
            stroke-width="2"
            d="M913 81V64H980V81 M920 65V81 M973 65V81 M913 71H980"
          />
          <path fill="#2c5660" d="M902 216H987V229H902Z" />
        </g>
        <g v-if="night">
          <path class="beam" d="M946 62L481 21V168Z" fill="url(#fm-beam)" />
          <circle cx="946" cy="63" r="60" fill="url(#fm-halo)" />
        </g>
        <g class="rocks">
          <path
            fill="url(#fm-cliff)"
            d="M779 314L796 285L825 274L834 241L884 226L972 224L993 235L1091 214L1225 174V423H1003L971 352L897 347L848 315Z"
          />
          <path
            fill="#789c93"
            d="M803 283L825 274L834 242L871 237L862 261L834 272L827 295L793 309Z M890 262L920 243L966 243L922 257L913 282L865 298Z"
          />
          <path
            fill="#edb16f"
            d="M823 274L834 243L866 239L842 252L834 273L815 284Z M879 275L907 254L935 246L909 259Z M796 286L814 280L783 309Z"
          />
          <path
            fill="#17465a"
            d="M842 317L860 280L885 273L870 298L902 286L920 256L986 241L958 281L934 304L925 333L964 348L914 338Z"
          />
          <path
            fill="#62c7c0"
            d="M766 314L846 311L912 345L948 347L899 355L867 341L882 360L781 347L833 336Z"
          />
          <path
            fill="#fff4d7"
            d="M747 312L847 309L909 341L935 345L899 345L844 318Z M781 333L838 332L865 344L837 336Z"
          />
          <path
            fill="url(#fm-turf)"
            d="M808 258Q850 214 930 215Q968 217 1011 217Q1052 201 1099 202Q1175 161 1226 158V280L1129 339L974 338Q994 286 1056 251Q945 221 808 258Z"
          />
          <path
            fill="#fff0b0"
            d="M951 218Q1148 222 1070 264Q1024 290 1020 323L984 327Q1015 274 1065 257Q1138 228 951 218Z"
          />
          <path
            fill="#2e8073"
            d="M852 235Q877 216 898 219Q896 207 912 208L932 219Z M1043 220Q1068 192 1095 202Q1127 177 1151 182Q1162 147 1228 150V231L1108 258L1142 202Z"
          />
          <path fill="#f39a53" d="M1050 216Q1063 185 1084 202Q1100 179 1121 193L1136 195Z" />
          <use href="#fm-pine" transform="translate(1188 266) scale(1.95 2.25)" />
          <use href="#fm-pine" transform="translate(1153 251) scale(1.32 1.5)" />
          <path
            fill="#16595d"
            d="M814 420Q861 367 914 367Q929 315 988 323Q1032 290 1062 310Q1066 262 1121 267Q1146 217 1226 218V430Z"
          />
          <path
            fill="#102f49"
            d="M915 415Q962 365 1008 379Q1033 332 1081 348Q1110 305 1150 331Q1184 289 1228 285V421Z"
          />
          <path
            fill="none"
            stroke="#75ad7d"
            stroke-width="3"
            d="M1086 364Q1080 326 1029 301M1053 318L1046 290M1071 338L1073 308M1064 329L1036 326M1098 353Q1107 315 1140 292M1122 309L1127 286M1108 324L1135 317"
          />
          <g fill="#ff945a">
            <path
              d="M1086 364Q1037 351 1030 366Q1053 378 1086 364 M1099 356Q1105 330 1144 337Q1127 359 1099 356M1077 351Q1051 322 1080 309Z"
            />
            <circle
              v-for="(v, i) in [
                '943 358',
                '965 341',
                '981 348',
                '1007 335',
                '1028 301',
                '1044 290',
                '1111 302',
                '1136 318',
                '1140 289',
                '1154 304',
                '1162 290',
                '1186 321',
                '1136 371',
                '928 377',
              ]"
              :key="i"
              :transform="'translate(' + v + ')'"
              :r="(i % 3) + 3"
            />
          </g>
          <path
            fill="#ffcc70"
            d="M1081 376Q1070 350 1043 344Q1043 368 1081 376 M1107 358Q1100 337 1124 324Q1131 347 1107 358 M935 403Q932 381 908 379Q913 397 935 403"
          />
        </g>
      </g>
    </svg>
  </div>
</template>
<style scoped>
.coast {
  --far: #a2cacc;
  --mid: #73b4bb;
  --near: #438d9e;
  --lamp: #ffe7a3;
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  background: linear-gradient(#a0dcee, #ffedc7 60%, #a2e8df 61%, #228eab);
}
:is(.night) .coast {
  --far: #7d78a1;
  --mid: #505e8a;
  --near: #2d4774;
  --lamp: #fff399;
  background: linear-gradient(#1a2a5a, #916797 60%, #27497a 61%, #173155);
}
.vista {
  position: absolute;
  height: 100%;
  width: auto;
  right: 0;
  bottom: 0;
}
.panorama .vista {
  width: 100%;
  transform: scaleX(-1);
}
@media (min-width: 851px) and (max-aspect-ratio: 5/4) {
  .panorama .vista {
    width: 125%;
    right: auto;
    left: -16%;
  }
}
@media (min-aspect-ratio: 5/2) {
  .panorama .vista {
    height: 125%;
    bottom: -22%;
  }
}
.coast:not(.panorama) .vista {
  mask-image: linear-gradient(90deg, transparent, #000 32%);
}
.coast:after {
  content: '';
  position: absolute;
  inset: 0;
  background: linear-gradient(100deg, #f1faf7 2%, #e3f6f4 30%, #d3f1edcc 39%, transparent 61%);
}
:is(.night) .coast:after {
  background: linear-gradient(100deg, #102743 1%, #172e53 30%, #193053dc 39%, transparent 62%);
}
.coast.panorama:after {
  background: linear-gradient(90deg, transparent 35%, #f3faf917);
}
.coast stop,
.coast .rocks,
.coast .beacon {
  transition:
    stop-color 0.55s,
    filter 0.55s;
}
:is(.night) .rocks {
  filter: hue-rotate(27deg) saturate(0.68) brightness(0.52);
}
:is(.night) .beacon {
  filter: saturate(0.8) brightness(0.82);
}
.coast .far,
.coast .headland {
  transition: transform 0.65s cubic-bezier(0.18, 0.75, 0.32, 1);
}
.far {
  transform: translate(calc(var(--drift, 0px) * -0.6), calc(var(--lift, 0px) * -0.4));
}
.headland {
  transform: translate(var(--drift, 0px), var(--lift, 0px));
}
.clouds {
  animation: float-clouds 25s ease-in-out infinite alternate;
}
.gulls {
  animation: glide 10s ease-in-out infinite alternate;
}
.sail {
  animation: sailing 18s ease-in-out infinite alternate;
  transform-origin: 611px 309px;
}
.sail.distant {
  animation-duration: 24s;
  animation-direction: alternate-reverse;
  transform-origin: 764px 268px;
}
.starlight,
.sun-path {
  animation: glint 3s ease-in-out infinite alternate;
}
.beam {
  transform-origin: 946px 62px;
  animation: sweep 7s ease-in-out infinite alternate;
}
@keyframes sweep {
  0% {
    transform: rotate(9deg);
    opacity: 0.55;
  }
  100% {
    transform: rotate(-14deg);
  }
}
@keyframes float-clouds {
  from {
    transform: translateX(-21px);
  }
  to {
    transform: translateX(22px);
  }
}
@keyframes glide {
  0% {
    transform: translate(-13px, 4px);
  }
  50% {
    transform: translate(3px, -7px);
  }
  100% {
    transform: translate(18px, 2px);
  }
}
@keyframes sailing {
  0% {
    transform: translateX(-27px) rotate(-2deg);
  }
  50% {
    transform: translateY(3px) rotate(2deg);
  }
  100% {
    transform: translateX(34px) rotate(-1deg);
  }
}
@keyframes glint {
  from {
    opacity: 0.55;
  }
  to {
    opacity: 1;
  }
}
:is(.still) .coast .vista :is(.headland, .far, .sail, .beam, .clouds, .gulls, .starlight, .sun-path) {
  animation: none !important;
  transition: none !important;
  transform: none !important;
}
@media (max-width: 650px) {
  .coast:not(.panorama) .vista {
    height: 163px;
  }
  .coast:not(.panorama):after {
    background: linear-gradient(#e4f7f6 0%, #ddf4f4 41%, transparent 71%);
  }
  :is(.night) .coast:not(.panorama):after {
    background: linear-gradient(#14294d 0%, #14294d 41%, transparent 70%);
  }
}
</style>
