// Text that must never appear in a recording: it is blurred wherever it shows.
export const SENSITIVE = [
  /\b100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d{1,3}\.\d{1,3}\b/, // Tailscale addresses
  /[\w.+-]+@[\w-]+\.[\w.]+/, // e-mail addresses
  /\b(?!192\.168\.|10\.|127\.|0\.)(\d{1,3}\.){3}\d{1,3}\b/, // public IPv4 addresses
  /\b([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\b/, // MAC addresses
  /tskey-|ghp_|github_pat_|sk-[A-Za-z0-9]{8}|BEGIN [A-Z ]*PRIVATE KEY/, // keys and tokens
];
