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
        ink: {
          DEFAULT: "#12171C",
          soft: "#1C242C",
          mute: "#3A4754",
        },
        mist: {
          DEFAULT: "#E8EEF2",
          deep: "#D5DEE6",
        },
        signal: {
          DEFAULT: "#1AA6A0",
          bright: "#2DD4BF",
          dim: "#0F766E",
        },
        sand: "#F3F0EA",
        danger: "#C2410C",
      },
      fontFamily: {
        display: ["var(--font-display)", "system-ui", "sans-serif"],
        body: ["var(--font-body)", "system-ui", "sans-serif"],
      },
      boxShadow: {
        panel: "0 18px 50px rgba(18, 23, 28, 0.12)",
      },
      backgroundImage: {
        orbit:
          "radial-gradient(1200px 600px at 10% -10%, rgba(45,212,191,0.18), transparent 55%), radial-gradient(900px 500px at 90% 0%, rgba(61,90,128,0.16), transparent 50%), linear-gradient(165deg, #F7F9FB 0%, #E8EEF2 48%, #DDE6ED 100%)",
        hero:
          "linear-gradient(135deg, rgba(18,23,28,0.92), rgba(18,23,28,0.55)), url('/hero-grain.svg')",
      },
    },
  },
  plugins: [],
} satisfies Config;
