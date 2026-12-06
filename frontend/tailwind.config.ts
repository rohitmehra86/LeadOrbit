import type { Config } from "tailwindcss";

export default {
  content: [
    "./src/pages/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/components/**/*.{js,ts,jsx,tsx,mdx}",
    "./src/app/**/*.{js,ts,jsx,tsx,mdx}",
  ],
  theme: {
    extend: {
      colors: {
        graphite: "#101820",
        "graphite-soft": "#152238",
        electric: {
          DEFAULT: "#0878F9",
          dim: "#0660C9",
          soft: "#EAF2FC",
          mist: "#F4F8FD",
        },
        slate: {
          deep: "#172B4D",
          DEFAULT: "#152238",
          mute: "#64748B",
          line: "#D7E2EF",
        },
        success: {
          DEFAULT: "#16A36A",
          soft: "#E8F7F0",
        },
        danger: {
          DEFAULT: "#C2410C",
          soft: "#FEF3EE",
        },
        warn: {
          DEFAULT: "#B45309",
          soft: "#FFF7ED",
        },
        // Back-compat aliases used across pages
        ink: {
          DEFAULT: "#152238",
          soft: "#172B4D",
          mute: "#64748B",
        },
        mist: {
          DEFAULT: "#EAF2FC",
          deep: "#D7E2EF",
        },
        signal: {
          DEFAULT: "#0878F9",
          bright: "#3B93FA",
          dim: "#0660C9",
        },
        sand: "#F4F8FD",
      },
      fontFamily: {
        display: ["var(--font-sans)", "Inter", "system-ui", "sans-serif"],
        body: ["var(--font-sans)", "Inter", "system-ui", "sans-serif"],
        sans: ["var(--font-sans)", "Inter", "system-ui", "sans-serif"],
      },
      boxShadow: {
        panel: "0 1px 2px rgba(21, 34, 56, 0.04), 0 8px 24px rgba(23, 43, 77, 0.06)",
        soft: "0 1px 2px rgba(21, 34, 56, 0.05)",
      },
      borderRadius: {
        panel: "12px",
      },
      backgroundImage: {
        orbit: "linear-gradient(180deg, #F4F8FD 0%, #EAF2FC 100%)",
        hero: "linear-gradient(135deg, #101820 0%, #172B4D 100%)",
      },
    },
  },
  plugins: [],
} satisfies Config;
