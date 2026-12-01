import type { NextConfig } from "next";

const publicApi = process.env.NEXT_PUBLIC_API_BASE_URL || "";
const apiProxyTarget = (
  process.env.API_PROXY_TARGET ||
  (publicApi.startsWith("http") ? publicApi : "") ||
  "http://127.0.0.1:43127"
).replace(/\/$/, "");

const nextConfig: NextConfig = {
  reactStrictMode: true,
  // Standalone output for the combined Render image (Next + Spring).
  output: "standalone",
  async rewrites() {
    return [
      {
        source: "/api-proxy/:path*",
        destination: `${apiProxyTarget}/:path*`,
      },
      // Keep Render health + direct API paths working on the public port.
      {
        source: "/livez",
        destination: `${apiProxyTarget}/livez`,
      },
      {
        source: "/api/v1/:path*",
        destination: `${apiProxyTarget}/api/v1/:path*`,
      },
      {
        source: "/actuator/:path*",
        destination: `${apiProxyTarget}/actuator/:path*`,
      },
      // Legacy Thymeleaf privacy + any unmatched Spring HTML (landing is now a Next route).
      {
        source: "/privacy",
        destination: `${apiProxyTarget}/privacy`,
      },
      {
        source: "/privacy-policy",
        destination: `${apiProxyTarget}/privacy-policy`,
      },
    ];
  },
};

export default nextConfig;
