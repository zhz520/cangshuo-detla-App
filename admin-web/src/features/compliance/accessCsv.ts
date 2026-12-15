/** Keep all untrusted text literal, including spreadsheet formulas and 63-bit identifiers. */
export function csvLine(fields:readonly string[]):string{
  return fields.map(raw=>{
    const safe=/^\s*[=+@-]|^[\t\r\n]|^\d{15,}$/.test(raw)?"'"+raw:raw
    return '"'+safe.replaceAll('"','""')+'"'
  }).join(',')
}
