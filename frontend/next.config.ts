import type { NextConfig } from "next";

// The Go api owns /api; this app is the frontend. In development and in
// production the rewrite keeps the browser on one origin, so no CORS and no
// absolute api urls in the client.
const apiOrigin = process.env.API_ORIGIN ?? "http://127.0.0.1:8000";

const nextConfig: NextConfig = {
  async rewrites() {
    return [{ source: "/api/:path*", destination: `${apiOrigin}/api/:path*` }];
  },
};

export default nextConfig;
