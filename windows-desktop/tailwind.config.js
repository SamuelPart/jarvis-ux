/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        obsidian: {
          DEFAULT: '#0B0C0E',
          elevated: '#14161A',
          panel: '#191C22',
        },
        alabaster: '#F5F5F7',
        titanium: {
          DEFAULT: '#8E929B',
          silver: '#D8DEE9',
          hairline: 'rgba(255, 255, 255, 0.10)',
        },
        polestar: {
          amber: '#E06D3B',
          amberSoft: 'rgba(224, 109, 59, 0.16)',
        },
      },
      fontFamily: {
        sans: ['"Plus Jakarta Sans"', '"Inter"', '-apple-system', 'BlinkMacSystemFont', 'sans-serif'],
        mono: ['"JetBrains Mono"', 'ui-monospace', 'SFMono-Regular', 'monospace'],
      },
      boxShadow: {
        spatial: '0 28px 80px rgba(0, 0, 0, 0.65), inset 0 1px 0 rgba(255, 255, 255, 0.08)',
        hairline: 'inset 0 1px 0 rgba(255, 255, 255, 0.10)',
      },
    },
  },
  plugins: [],
};
