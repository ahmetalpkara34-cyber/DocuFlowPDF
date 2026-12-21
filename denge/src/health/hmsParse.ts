/** Sums numeric field values whose key matches `re` anywhere inside a HMS result object. */
export function sumHmsField(obj: unknown, re: RegExp): number {
  let total = 0;
  const walk = (o: unknown) => {
    if (Array.isArray(o)) o.forEach(walk);
    else if (o && typeof o === 'object') {
      for (const [k, v] of Object.entries(o)) {
        if (k === 'fieldValues' && v && typeof v === 'object') {
          for (const [fk, fv] of Object.entries(v)) if (re.test(fk) && typeof fv === 'number') total += fv;
        } else walk(v);
      }
    }
  };
  walk(obj);
  return total;
}
