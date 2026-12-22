import frappeUIPreset from 'frappe-ui/tailwind';

// Keep Frappe UI's actual preset (design tokens, themePlugin, forms, darkMode,
// spacing, hoverOnlyWhenSupported) while excluding the unused editor typography
// plugin/safelist (`prose`, `prose-v3`) and scoping content scanning strictly
// to the Frappe UI components imported by PlySense.
const { safelist: _unusedSafelist, plugins: presetPlugins = [], ...basePreset } = frappeUIPreset;
// frappe-ui/tailwind/preset.js registers [forms, typography, themePlugin, lucideIconsPlugin].
// Drop only the unused @tailwindcss/typography plugin (index 1) while keeping forms,
// design tokens, dark mode, spacing, hoverOnlyWhenSupported, and lucideIconsPlugin.
const filteredPlugins = presetPlugins.length === 4
  ? presetPlugins.filter((_, idx) => idx !== 1)
  : presetPlugins;

const USED_FRAPPE_DIRS = [
  'Alert',
  'Badge',
  'Button',
  'Dialog',
  'Dialogs.vue',
  'Divider',
  'FrappeUIProvider',
  'InputLabeling',
  'Popover',
  'Progress',
  'Select',
  'Slider',
  'Spinner',
  'TabButtons',
  'Textarea',
  'Toast',
  'Tooltip',
  'shared',
];

/** @type {import('tailwindcss').Config} */
export default {
  presets: [{ ...basePreset, plugins: filteredPlugins }],
  darkMode: ['selector', '[data-theme="dark"]'],
  content: [
    './index.html',
    './src/**/*.{vue,js,ts,jsx,tsx}',
    ...USED_FRAPPE_DIRS.map((entry) =>
      entry.endsWith('.vue')
        ? `./node_modules/frappe-ui/src/components/${entry}`
        : `./node_modules/frappe-ui/src/components/${entry}/**/*.{vue,js,ts}`,
    ),
    './node_modules/frappe-ui/src/composables/**/*.{js,ts}',
    './node_modules/frappe-ui/src/utils/**/*.{js,ts}',
  ],
  theme: {
    extend: {
      fontFamily: {
        sans: ['Inter', 'ui-sans-serif', '-apple-system', 'BlinkMacSystemFont', 'Segoe UI', 'sans-serif'],
        mono: ['JetBrains Mono', 'ui-monospace', 'SFMono-Regular', 'Menlo', 'monospace'],
      },
    },
  },
  plugins: [],
};
