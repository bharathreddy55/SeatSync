const usdFormatter = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' });

export function formatUsdMinor(cents: number) {
  return usdFormatter.format(cents / 100);
}
