(function () {
  if (window.__codehubConsole) return; window.__codehubConsole = true;
  var MAXD = 4, MAXN = 100;
  function ctor(o) { try { var p = Object.getPrototypeOf(o); return p && p.constructor && p.constructor.name; } catch (e) { return ''; } }
  function str(v, seen, d, top) {
    var t = typeof v;
    if (v === null) return 'null';
    if (t === 'undefined') return 'undefined';
    if (t === 'string') return top ? v : JSON.stringify(v);
    if (t === 'number' || t === 'boolean') return (v === 0 && 1 / v < 0) ? '-0' : String(v);
    if (t === 'bigint') return v + 'n';
    if (t === 'symbol') return v.toString();
    if (t === 'function') return '[Function' + (v.name ? ': ' + v.name : ' (anonymous)') + ']';
    if (v instanceof Error) return (d === 0 && v.stack && String(v.stack).indexOf(v.message) >= 0) ? String(v.stack) : (d === 0 ? v.name + ': ' + v.message : '[' + v.name + ': ' + v.message + ']');
    if (seen.indexOf(v) >= 0) return '[Circular]';
    if (v instanceof Date) return isNaN(v) ? 'Invalid Date' : v.toISOString();
    if (v instanceof RegExp) return String(v);
    var name = ctor(v), out = [], i;
    if (typeof Node !== 'undefined' && v instanceof Node) return '<' + (v.nodeName || 'node').toLowerCase() + (v.id ? '#' + v.id : '') + '>';
    if (typeof Window !== 'undefined' && v instanceof Window) return '[Window]';
    if (d >= MAXD) return Array.isArray(v) ? '[Array]' : '[' + (name || 'Object') + ']';
    seen = seen.concat([v]);
    if (Array.isArray(v)) {
      for (i = 0; i < v.length && i < MAXN; i++) out.push(str(v[i], seen, d + 1, false));
      if (v.length > MAXN) out.push('... ' + (v.length - MAXN) + ' more items');
      return '[' + (out.length ? ' ' + out.join(', ') + ' ' : '') + ']';
    }
    if (v instanceof Map) {
      v.forEach(function (val, k) { if (out.length < MAXN) out.push(str(k, seen, d + 1, false) + ' => ' + str(val, seen, d + 1, false)); });
      return 'Map(' + v.size + ') {' + (out.length ? ' ' + out.join(', ') + ' ' : '') + '}';
    }
    if (v instanceof Set) {
      v.forEach(function (val) { if (out.length < MAXN) out.push(str(val, seen, d + 1, false)); });
      return 'Set(' + v.size + ') {' + (out.length ? ' ' + out.join(', ') + ' ' : '') + '}';
    }
    if (typeof Promise !== 'undefined' && v instanceof Promise) return 'Promise {}';
    var keys; try { keys = Object.keys(v); } catch (e) { keys = []; }
    for (i = 0; i < keys.length && i < MAXN; i++) {
      var val; try { val = v[keys[i]]; } catch (e) { val = '<error>'; }
      var k = /^[A-Za-z_$][\w$]*$/.test(keys[i]) ? keys[i] : JSON.stringify(keys[i]);
      out.push(k + ': ' + str(val, seen, d + 1, false));
    }
    if (keys.length > MAXN) out.push('... ' + (keys.length - MAXN) + ' more properties');
    var prefix = (name && name !== 'Object') ? name + ' ' : '';
    return prefix + '{' + (out.length ? ' ' + out.join(', ') + ' ' : '') + '}';
  }
  function fmt(args) {
    var a = Array.prototype.slice.call(args), parts = [];
    if (typeof a[0] === 'string' && a[0].indexOf('%') >= 0 && a.length > 1) {
      var n = 1;
      parts.push(a.shift().replace(/%([sdifoOjc%])/g, function (m, f) {
        if (f === '%') return '%';
        if (n > a.length) return m;
        var x = a[n - 1]; n++;
        if (f === 'c') return '';
        if (f === 's') return typeof x === 'string' ? x : str(x, [], 0, false);
        if (f === 'd' || f === 'i') return typeof x === 'object' && x !== null ? 'NaN' : String(f === 'i' ? parseInt(x, 10) : Number(x));
        if (f === 'f') return String(parseFloat(x));
        if (f === 'j') { try { return JSON.stringify(x); } catch (e) { return '[Circular]'; } }
        return str(x, [], 0, false);
      }));
      a = a.slice(n - 1);
    }
    for (var i = 0; i < a.length; i++) parts.push(str(a[i], [], 0, true));
    return parts.join(' ');
  }
  var NAMES = ['log', 'info', 'debug', 'warn', 'error', 'trace', 'dir', 'table'], REAL = {};
  NAMES.forEach(function (m) { REAL[m] = (console[m] || console.log).bind(console); });
  NAMES.forEach(function (m) {
    var level = (m === 'warn' || m === 'error') ? m : 'log';
    console[m] = function () {
      var s; try { s = fmt(arguments); } catch (e) { s = Array.prototype.join.call(arguments, ' '); }
      REAL[level](s);
    };
  });
})();
