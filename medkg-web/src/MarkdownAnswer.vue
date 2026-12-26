<script lang="ts">
import MarkdownIt from 'markdown-it'

// 模型输出不可信。禁用原始 HTML 和外部图片，避免自动发出第三方请求。
const markdown = new MarkdownIt({ html: false, breaks: true }).disable('image')
markdown.validateLink = url => /^https?:\/\//i.test(url)
markdown.renderer.rules.link_open = (tokens, index, options, env, renderer) => {
  tokens[index].attrSet('target', '_blank')
  tokens[index].attrSet('rel', 'noopener noreferrer')
  return renderer.renderToken(tokens, index, options)
}
</script>

<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ text: string }>()
const html = computed(() => markdown.render(props.text))
</script>

<template>
  <div class="markdown-answer" v-html="html"></div>
</template>

<style scoped>
.markdown-answer { line-height: 1.85; overflow-wrap: anywhere; color: #213d5c }
.markdown-answer :deep(:is(h1,h2,h3,h4,h5,h6)) { display: block; color: #123458; font-size: 1.08em; margin: 1.2em 0 .4em; line-height: 1.55 }
.markdown-answer :deep(:is(h1,h2)) { font-size: 1.22em }
.markdown-answer :deep(strong) { color: #102f53; font-weight: 700 }
.markdown-answer :deep(:is(p,ul,ol,pre,blockquote,table)) { margin: .7em 0 }
.markdown-answer :deep(:is(ul,ol)) { padding-left: 1.55em }
.markdown-answer :deep(li) { margin: .25em 0 }
.markdown-answer :deep(li::marker) { color: #316fd7 }
.markdown-answer :deep(a) { color: var(--blue); text-decoration: underline }
.markdown-answer :deep(blockquote) { border-left: 3px solid #8ab4f8; padding: 4px 14px; background: #f4f8ff }
.markdown-answer :deep(code) { font-size: .92em; background: #eef4fc; padding: 2px 5px; border-radius: 4px }
.markdown-answer :deep(pre) { overflow-x: auto; padding: 14px; background: #f3f6fa; border-radius: 10px }
.markdown-answer :deep(pre code) { padding: 0; background: none }
.markdown-answer :deep(table) { display: block; max-width: 100%; overflow-x: auto; border-collapse: collapse; font-size: .94em }
.markdown-answer :deep(:is(th,td)) { border: 1px solid var(--line); padding: 7px 12px; min-width: 6em }
.markdown-answer :deep(th) { background: #eff5ff }
.markdown-answer :deep(hr) { border: none; border-top: 1px solid var(--line); margin: 1.2em 0 }
.markdown-answer :deep(> :first-child) { margin-top: 0 }
.markdown-answer :deep(> :last-child) { margin-bottom: 0 }
</style>
