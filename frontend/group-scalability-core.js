/* Pure helpers shared by the browser benchmark and its Node regression test. */
(function (root) {
  'use strict';

  const ID_PATTERN = /^[A-Za-z0-9_-]{6,20}$/;

  function validateSettings(runId, count, delay) {
    if (!ID_PATTERN.test(runId)) throw new Error('Run ID must be 6–20 letters, digits, - or _.');
    if (!Number.isSafeInteger(count) || count < 1 || count > 100)
      throw new Error('Message count must be 1–100.');
    if (!Number.isSafeInteger(delay) || delay < 50 || delay > 5000)
      throw new Error('Send interval must be 50–5000 ms.');
    return { runId, count, delay };
  }

  function buildMessage(runId, index, count, estimatedServerSentMs, senderClockRttMs = 0) {
    validateSettings(runId, count, 200);
    if (!Number.isSafeInteger(index) || index < 1 || index > count)
      throw new Error('Sequence number outside run.');
    if (!Number.isSafeInteger(estimatedServerSentMs) || estimatedServerSentMs < 1)
      throw new Error('Invalid send timestamp.');
    if (!Number.isSafeInteger(senderClockRttMs) || senderClockRttMs < 0 || senderClockRttMs > 60000)
      throw new Error('Invalid sender clock calibration RTT.');
    return {
      text: `GSCALE|${runId}|${index}|${count}|${estimatedServerSentMs}|${senderClockRttMs}`,
      clientMessageId: `gscale-${runId}-${String(index).padStart(3, '0')}`
    };
  }

  function parseMessage(message, runId, count, conversationId) {
    if (!message || Number(message.conversationId) !== Number(conversationId)) return null;
    if (typeof message.text !== 'string') return null;
    const parts = message.text.split('|');
    if (parts.length !== 6 || parts[0] !== 'GSCALE' || parts[1] !== runId) return null;
    const seq = Number(parts[2]);
    const declaredCount = Number(parts[3]);
    const sentServerMs = Number(parts[4]);
    const senderClockRttMs = Number(parts[5]);
    if (!Number.isSafeInteger(seq) || seq < 1 || seq > count || declaredCount !== count ||
        !Number.isSafeInteger(sentServerMs) || sentServerMs < 1 ||
        !Number.isSafeInteger(senderClockRttMs) || senderClockRttMs < 0 || senderClockRttMs > 60000) return null;
    if (message.clientMessageId !== `gscale-${runId}-${String(seq).padStart(3, '0')}`) return null;
    return { seq, sentServerMs, senderClockRttMs };
  }

  function summarizeLatencies(values) {
    const numbers = values.filter(Number.isFinite).sort((a, b) => a - b);
    if (!numbers.length) return null;
    const mean = numbers.reduce((a, b) => a + b, 0) / numbers.length;
    const median = numbers.length % 2 ? numbers[(numbers.length - 1) / 2]
      : (numbers[numbers.length / 2 - 1] + numbers[numbers.length / 2]) / 2;
    return {
      count: numbers.length,
      averageMs: mean,
      medianMs: median,
      p95Ms: numbers[Math.ceil(0.95 * numbers.length) - 1],
      minMs: numbers[0],
      maxMs: numbers[numbers.length - 1]
    };
  }

  function csvCell(value) {
    const str = value == null ? '' : String(value);
    return '"' + str.replace(/"/g, '""') + '"';
  }

  function toCsv(rows, columns) {
    return [columns.map(csvCell).join(','),
      ...rows.map(row => columns.map(k => csvCell(row[k])).join(','))].join('\r\n') + '\r\n';
  }

  const api = { validateSettings, buildMessage, parseMessage, summarizeLatencies, toCsv };
  root.GroupScaleCore = api;
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
})(typeof globalThis === 'undefined' ? this : globalThis);
