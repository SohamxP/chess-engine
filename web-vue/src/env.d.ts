/// <reference types="vite/client" />

declare module '*.vue' {
  import type { DefineComponent } from 'vue';
  const component: DefineComponent<Record<string, unknown>, Record<string, unknown>, unknown>;
  export default component;
}

declare module 'frappe-ui/tailwind' {
  const preset: Record<string, unknown>;
  export default preset;
}

declare module '@benchmarks/lab_datasets.json' {
  const data: Record<string, unknown>;
  export default data;
}
