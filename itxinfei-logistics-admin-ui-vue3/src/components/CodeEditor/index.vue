<template>
  <div ref="hostRef" class="code-editor"></div>
</template>

<script setup lang="ts">
/**
 * CodeMirror 6 轻封装（WD-05 面单模板源码编辑用）。
 *
 * 为什么不用现成的 vue-codemirror：它内部固定 `import { basicSetup } from "codemirror"`，
 * 而本仓库 `codemirror` 包被 codegen 页面占用在 v5（5.65.21），v6 的 umbrella 包装不进来，
 * 直接引 vue-codemirror 会在构建期解析到错误的包。这里改为显式组装 @codemirror/* v6 扩展，
 * 彻底绕开同名包冲突，也不影响既有 codegen 页面。
 *
 * 基础能力固定提供：行号、括号/标签高亮、历史撤销、搜索、HTML 自动补全、换行。
 * 通过 `insert(text)` 暴露「插入变量占位符」能力。
 */
import { onBeforeUnmount, onMounted, ref, watch } from "vue";
import { Compartment, EditorState, type Extension } from "@codemirror/state";
import {
  EditorView,
  drawSelection,
  highlightActiveLine,
  highlightActiveLineGutter,
  highlightSpecialChars,
  keymap,
  lineNumbers,
  rectangularSelection,
} from "@codemirror/view";
import { defaultKeymap, history, historyKeymap, indentWithTab } from "@codemirror/commands";
import { html } from "@codemirror/lang-html";
import { autocompletion, completionKeymap } from "@codemirror/autocomplete";
import { highlightSelectionMatches, searchKeymap } from "@codemirror/search";

const props = withDefaults(
  defineProps<{
    modelValue: string;
    /** 追加扩展（语言/主题等）；基础能力已内置，不必重复传 */
    extensions?: Extension;
    readOnly?: boolean;
  }>(),
  { extensions: undefined, readOnly: false }
);

const emit = defineEmits<{
  (e: "update:modelValue", value: string): void;
}>();

const hostRef = ref<HTMLDivElement>();
let view: EditorView | undefined;

/** 扩展与只读态走 Compartment：外部改动无需重建整个编辑器 */
const extCompartment = new Compartment();
const readOnlyCompartment = new Compartment();

const editorTheme = EditorView.theme({
  "&": { height: "100%", fontSize: "var(--font-body)" },
  ".cm-scroller": { fontFamily: "var(--font-num)", lineHeight: "1.6" },
  ".cm-content": { padding: "var(--space-2) 0" },
  ".cm-gutters": {
    backgroundColor: "var(--surface-page)",
    color: "var(--text-placeholder)",
    border: "none",
  },
  "&.cm-focused": { outline: "none" },
});

const baseExtensions: Extension[] = [
  lineNumbers(),
  highlightActiveLineGutter(),
  highlightActiveLine(),
  highlightSpecialChars(),
  history(),
  drawSelection(),
  rectangularSelection(),
  highlightSelectionMatches(),
  autocompletion(),
  html(),
  keymap.of([
    ...defaultKeymap,
    ...historyKeymap,
    ...searchKeymap,
    ...completionKeymap,
    indentWithTab,
  ]),
  EditorView.lineWrapping,
  editorTheme,
  readOnlyCompartment.of(EditorState.readOnly.of(false)),
  extCompartment.of(props.extensions ?? []),
];

onMounted(() => {
  if (!hostRef.value) return;
  const state = EditorState.create({
    doc: props.modelValue,
    extensions: [
      ...baseExtensions,
      EditorView.updateListener.of((update) => {
        if (update.docChanged) {
          emit("update:modelValue", update.state.doc.toString());
        }
      }),
    ],
  });
  view = new EditorView({ state, parent: hostRef.value });
});

watch(
  () => props.extensions,
  (extensions) => {
    view?.dispatch({
      effects: extCompartment.reconfigure(extensions ?? []),
    });
  }
);

watch(
  () => props.readOnly,
  (readOnly) => {
    view?.dispatch({
      effects: readOnlyCompartment.reconfigure(EditorState.readOnly.of(readOnly)),
    });
  },
  { immediate: true }
);

watch(
  () => props.modelValue,
  (value) => {
    const current = view?.state.doc.toString();
    if (view && value !== current) {
      view.dispatch({ changes: { from: 0, to: current?.length ?? 0, insert: value } });
    }
  }
);

/** 在光标处插入文本（供「变量插入」按钮调用） */
function insert(text: string): void {
  if (!view) return;
  const { from, to } = view.state.selection.main;
  const anchor = from + text.length;
  view.dispatch({
    changes: { from, to, insert: text },
    selection: { anchor },
  });
  view.focus();
}

defineExpose({ insert });

onBeforeUnmount(() => {
  view?.destroy();
  view = undefined;
});
</script>

<style lang="scss" scoped>
.code-editor {
  height: 440px;
  overflow: hidden;
  border: var(--el-border-width) var(--el-border-style) var(--el-border-color);
  border-radius: var(--radius-sm);
}
</style>
