import {
  Bot,
  Headset,
  Feather,
  FileText,
  ChartColumnIncreasing,
  Languages,
  Mail,
  Workflow,
} from 'lucide-vue-next'

export const symbols = {
  Headset,
  Feather,
  ChartColumnIncreasing,
  FileText,
  Languages,
  Mail,
  Bot,
  Workflow,
}
export type Kind = '智能体' | '工作流'
export type Entry = {
  id: string
  name: string
  kind: Kind
  icon: keyof typeof symbols
  color: string
  summary: string
  steps: string[]
  edited: string
}

export const examples: Entry[] = [
  {
    id: 'support',
    name: '智能客服助手',
    kind: '智能体',
    icon: 'Headset',
    color: 'green',
    summary: '结合企业知识库，自动解答客户咨询',
    steps: ['识别问题', '检索知识库', '生成答复'],
    edited: '5 分钟前',
  },
  {
    id: 'copy',
    name: '多平台文案生成',
    kind: '工作流',
    icon: 'Feather',
    color: 'purple',
    summary: '为不同社交平台批量生成营销文案',
    steps: ['提取商品卖点', '生成多平台文案', '内容审核'],
    edited: '28 分钟前',
  },
  {
    id: 'sales',
    name: '销售数据分析',
    kind: '工作流',
    icon: 'ChartColumnIncreasing',
    color: 'blue',
    summary: '分析销售数据，生成可视化经营报告',
    steps: ['读取销售数据', '汇总指标', '生成报告'],
    edited: '1 小时前',
  },
  {
    id: 'report',
    name: '自动周报生成',
    kind: '工作流',
    icon: 'FileText',
    color: 'orange',
    summary: '汇总本周工单和项目进展，整理成周报',
    steps: ['读取工单', '提取关键进展', '生成周报'],
    edited: '3 小时前',
  },
  {
    id: 'mail',
    name: '邮件分类助手',
    kind: '智能体',
    icon: 'Mail',
    color: 'blue',
    summary: '识别邮件主题，标记优先级',
    steps: ['读取邮件', '分类', '标记优先级'],
    edited: '昨天',
  },
  {
    id: 'translate',
    name: '多语言翻译',
    kind: '智能体',
    icon: 'Languages',
    color: 'purple',
    summary: '按专业术语表翻译产品说明',
    steps: ['识别语种', '检索术语', '翻译文档'],
    edited: '昨天',
  },
]

export const runs = [
  { app: examples[0], source: 'API 调用', state: '成功', cost: '1.28 s', tokens: '1,248', time: '刚刚' },
  {
    app: examples[1],
    source: '手动触发',
    state: '成功',
    cost: '3.65 s',
    tokens: '2,560',
    time: '3 分钟前',
  },
  {
    app: examples[2],
    source: '定时触发',
    state: '失败',
    cost: '0.82 s',
    tokens: '0',
    time: '12 分钟前',
    error: '示例数据源连接超时。请先检查销售数据连接，再重新运行。',
  },
  {
    app: examples[3],
    source: '定时触发',
    state: '成功',
    cost: '5.43 s',
    tokens: '3,446',
    time: '26 分钟前',
  },
  {
    app: examples[4],
    source: 'API 调用',
    state: '成功',
    cost: '1.03 s',
    tokens: '962',
    time: '42 分钟前',
  },
  {
    app: examples[5],
    source: '手动触发',
    state: '成功',
    cost: '2.05 s',
    tokens: '1,562',
    time: '1 小时前',
  },
]
export type Run = (typeof runs)[number]
