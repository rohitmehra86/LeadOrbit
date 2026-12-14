import type { NextConfig } from "next";

const publicApi = process.env.NEXT_PUBLIC_API_BASE_URL || "";
const apiProxyTarget = (
  process.env.API_PROXY_TARGET ||
  (publicApi.startsWith("http") ? publicApi : "") ||
  "http://127.0.0.1:43127"
).replace(/\/$/, "");

const nextConfig: NextConfig = {
  reactStrictMode: true,
  // Dev only: Next 16 blocks dev scripts/HMR for hosts other than localhost, which left
  // http://127.0.0.1:34127 (our FRONTEND_URL / Meta OAuth return) stuck on "Checking session…".
  // To test on a phone over Wi-Fi, add this PC's LAN IP here (e.g. "192.168.1.20").
  allowedDevOrigins: ["127.0.0.1"],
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
        source: "/readyz",
        destination: `${apiProxyTarget}/readyz`,
      },
      {
        source: "/api/v1/:path*",
        destination: `${apiProxyTarget}/api/v1/:path*`,
      },
      {
        source: "/actuator/:path*",
        destination: `${apiProxyTarget}/actuator/:path*`,
      },
      // /privacy, /privacy-policy, /terms, /terms-of-service are Next.js routes
      // (Meta App Dashboard + product legal URLs).
    ];
  },
};

export default nextConfig;
