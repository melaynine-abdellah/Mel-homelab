// Text that must never appear in a recording: a solid black box covers it wherever it shows.
export const SENSITIVE = [
  /\b(?:\d{1,3}\.){3}\d{1,3}(?::\d{2,5})?\b/, // IPv4 addresses, local ones too, with their port
  /\b192\.168\.\d{1,3}\./, // a local address cut short by the layout
  /\b(?=[0-9a-f:]*(?:::|[a-f]))[0-9a-f]{1,4}(?::{1,2}[0-9a-f]{0,4}){2,7}/i, // IPv6 addresses
  /\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\b/i, // MAC addresses
  /[\w.+-]+@[\w-]+\.[\w.]+/, // e-mail addresses
  /\b\w+@(?:pam|pve)\b/, // Proxmox accounts
  /[\w.-]*(?:duckdns\.org|sslip\.io|ts\.net)\b/, // public host names
  /\borg_[0-9a-z]{20,}\b/, // account and organization IDs of model providers
  /tskey-|ghp_|github_pat_|sk-[A-Za-z0-9]{8}|BEGIN [A-Z ]*PRIVATE KEY/, // keys and tokens
];
