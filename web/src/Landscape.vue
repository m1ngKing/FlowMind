<script setup lang="ts">
import { onMounted, ref } from 'vue'

const painting = ref<HTMLCanvasElement>()
onMounted(() => {
  const canvas = painting.value!
  const c = canvas.getContext('2d')!
  const width = 1040
  const height = 208
  // A fixed seed keeps every crest and ink stroke stable across renders.
  let seed = 617
  const random = () => (seed = (seed * 16807) % 2147483647) / 2147483647
  c.scale(2, 2)
  function wash(y: number, h: number, colors: string[]) {
    const g = c.createLinearGradient(0, y, 0, y + h)
    colors.forEach((color, i) => g.addColorStop(i / (colors.length - 1), color))
    return g
  }
  function line(x: number, y: number, length: number, ink: string, weight: number) {
    c.fillStyle = ink
    c.fillRect(x, y, length, weight)
  }
  c.fillStyle = wash(0, 149, ['#c5e9e8', '#e6f5ee', '#fcf7db'])
  c.fillRect(0, 0, width, height)
  const sun = c.createRadialGradient(735, 74, 14, 735, 74, 138)
  sun.addColorStop(0, '#fff5d9')
  sun.addColorStop(1, '#fff3d300')
  c.fillStyle = sun
  c.fillRect(580, 0, 320, 175)
  c.fillStyle = '#fffef0'
  c.beginPath()
  c.arc(735, 74, 22, 0, Math.PI * 2)
  c.fill()
  for (let i = 0; i < 42; i++) {
    line(405 + random() * 620, 25 + random() * 87, 5 + random() * 120, '#ffffff42', random() * 1.6)
  }
  // Broken contours, softer distant ridges and a wooded shore.
  function ridge(
    points: number[][],
    base: number,
    top: string,
    bottom: string,
    rough: number,
    trees = 0,
  ) {
    const edge: number[][] = []
    function divide(x: number, y: number, u: number, v: number) {
      if (u - x < 1.6) {
        edge.push([x, y])
        return
      }
      const mid = (x + u) / 2
      const shift = (random() - 0.5) * Math.pow(u - x, 0.69) * rough
      divide(x, y, mid, (y + v) / 2 + shift)
      divide(mid, (y + v) / 2 + shift, u, v)
    }
    points.slice(1).forEach(([x, y], i) => divide(points[i][0], points[i][1], x, y))
    const first = points[0][0],
      last = points.at(-1)![0]
    const minY = Math.min(...points.map((p) => p[1]))
    c.fillStyle = wash(minY, base - minY, [top, bottom])
    c.beginPath()
    c.moveTo(first, base)
    for (const [x, y] of edge) c.lineTo(x, y)
    c.lineTo(last, base)
    c.fill()
    if (trees) {
      for (const [x, y] of edge) {
        const h = trees * (0.24 + random() ** 3) * Math.min(1, (base - y) / 20)
        pine(x, y + 2, h, top)
      }
    }
  }
  function pine(x: number, y: number, h: number, ink: string) {
    if (h < 1) return
    c.fillStyle = ink
    c.beginPath()
    c.moveTo(x, y - h)
    for (let j = 1; j < 9; j++) c.lineTo(x + ((j % 2 ? 0.1 : 0.18) * h * j) / 8, y - h + (j * h) / 8)
    for (let j = 8; j > 0; j--) c.lineTo(x - ((j % 2 ? 0.11 : 0.17) * h * j) / 8, y - h + (j * h) / 8)
    c.fill()
  }
  ridge(
    [
      [0, 120],
      [410, 90],
      [487, 108],
      [568, 60],
      [622, 94],
      [674, 76],
      [720, 98],
      [816, 49],
      [841, 62],
      [936, 32],
      [1042, 54],
    ],
    151,
    '#9ecfcd',
    '#e5f4e7',
    0.93,
  )
  ridge(
    [
      [0, 88],
      [390, 68],
      [464, 106],
      [505, 93],
      [570, 116],
      [655, 91],
      [704, 117],
      [820, 76],
      [887, 102],
      [1004, 35],
      [1042, 43],
    ],
    151,
    '#77bbb7',
    '#e1f3e9',
    1.13,
  )
  ridge(
    [
      [110, 92],
      [388, 65],
      [476, 129],
      [553, 101],
      [618, 129],
      [690, 114],
      [738, 138],
      [860, 83],
      [891, 91],
      [951, 67],
      [1042, 104],
    ],
    151,
    '#53aba6',
    '#c1e4da',
    0.95,
  )
  ridge(
    [
      [80, 100],
      [444, 80],
      [499, 114],
      [548, 123],
      [595, 139],
      [677, 151],
    ],
    151,
    '#388f91',
    '#a5d8c8',
    0.74,
    4,
  )
  ridge(
    [
      [705, 151],
      [764, 135],
      [813, 125],
      [844, 108],
      [891, 93],
      [923, 98],
      [981, 63],
      [1042, 28],
    ],
    151,
    '#207978',
    '#8ac9b8',
    0.95,
    5,
  )
  c.fillStyle = wash(150, 58, ['#e0f5e6', '#a6dfd5', '#77c2bf'])
  c.fillRect(0, 150, width, 58)
  for (let i = 0; i < 550; i++) {
    const y = random()
    line(
      390 + random() * 680,
      150 + y * 58,
      random() * 45,
      random() > 0.6 ? '#70bfb63d' : '#ffffff82',
      0.25 + 0.65 * y,
    )
    if (i < 70)
      line(735 + (random() - 0.55) * (20 + y * 100), 150 + y * 58, 3 + random() * 13, '#fffbe1c0', 0.6)
  }
  ridge(
    [
      [300, 75],
      [442, 112],
      [514, 136],
      [543, 147],
      [599, 156],
    ],
    156,
    '#147775',
    '#65b6a6',
    0.65,
    8,
  )
  ridge(
    [
      [777, 155],
      [824, 144],
      [855, 138],
      [893, 117],
      [935, 119],
      [986, 101],
      [1044, 64],
    ],
    155,
    '#106769',
    '#65afa3',
    0.72,
    8,
  )
  ridge(
    [
      [895, 168],
      [943, 157],
      [993, 141],
      [1041, 113],
    ],
    168,
    '#12595c',
    '#1e7875',
    0.7,
    14,
  )
  for (let i = 0; i < 75; i++)
    line(890 + random() * 154, 168 + random() * 15, 8 + random() * 35, '#227c7452', 0.7)
  ridge(
    [
      [209, 136],
      [360, 149],
      [456, 163],
      [531, 185],
      [585, 209],
    ],
    210,
    '#207b71',
    '#236e63',
    0.7,
    16,
  )
  ridge(
    [
      [842, 210],
      [946, 192],
      [992, 174],
      [1042, 165],
    ],
    210,
    '#0b615e',
    '#114f49',
    0.9,
    15,
  )
  for (let i = 0; i < 32; i++) {
    const x = 976 + random() * 70
    pine(x, 197 - (x - 976) * 0.26, random() * 34 + 8, '#114f49')
  }
  // A small sail and its reflection.
  c.fillStyle = '#174c50'
  c.fill(new Path2D('M687 173 L713 172 L708 176 L692 176 Z'))
  line(700, 139, 1, '#316966', 34)
  c.fillStyle = '#fffef3'
  c.fill(new Path2D('M699 139 L699 171 L686 171 Q693 161 699 139'))
  c.fillStyle = '#eb9050'
  c.fill(new Path2D('M702 148 L702 170 L712 170 Z'))
  for (let i = 0; i < 15; i++)
    line(689 + random() * 13, 177 + i * 0.85, random() * 14, i % 3 ? '#fffbdfad' : '#477f7d77', 0.65)
  c.lineWidth = 1.5
  c.lineCap = 'round'
  c.strokeStyle = '#356562'
  for (const [x, y, s] of [
    [602, 49, 1],
    [626, 36, 0.7],
    [653, 49, 0.5],
    [859, 48, 0.52],
    [871, 39, 0.36],
  ]) {
    c.save()
    c.translate(x, y)
    c.scale(s, s)
    c.stroke(new Path2D('M-8 -2 Q-3 -2 0 2 Q3 -3 8 -4'))
    c.restore()
  }
  const mist = c.createLinearGradient(0, 0, 666, 0)
  mist.addColorStop(0, '#e5f7f2')
  mist.addColorStop(0.4, '#e5f7f2')
  mist.addColorStop(0.58, '#e5f7f2ed')
  mist.addColorStop(0.83, '#e5f7f255')
  mist.addColorStop(1, '#e5f7f200')
  c.fillStyle = mist
  c.fillRect(0, 0, 666, height)
  const pixels = c.getImageData(0, 0, canvas.width, canvas.height)
  for (let k = 0; k < pixels.data.length; k += 4) {
    const grain = (random() - 0.5) * 11
    for (let j = 0; j < 3; j++) pixels.data[k + j] += grain
  }
  c.putImageData(pixels, 0, 0)
})
</script>

<template>
  <canvas ref="painting" width="2080" height="416" aria-hidden="true"></canvas>
</template>
