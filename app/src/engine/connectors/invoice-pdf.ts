import { useWorld } from '../../store/world';
import type { Invoice } from '../types';

/**
 * Real PDF invoices with jsPDF (lazy-loaded). Blob URLs do not survive a page
 * reload, so the store keeps the invoice data and the PDF is re-rendered on demand.
 */

const cache = new Map<string, string>();
const cacheKey = (inv: Invoice) => `${inv.invoice_no}:${inv.createdAt}`;

const inr = (n: number) => `Rs. ${n.toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;

export async function renderInvoicePdf(inv: Invoice): Promise<string> {
  const cached = cache.get(cacheKey(inv));
  if (cached) return cached;

  const { jsPDF } = await import('jspdf');
  const doc = new jsPDF({ unit: 'mm', format: 'a5' });
  const left = 12;
  const right = 136;

  doc.setFillColor(178, 74, 38);
  doc.rect(0, 0, 148, 26, 'F');
  doc.setTextColor(255, 255, 255);
  doc.setFont('helvetica', 'bold');
  doc.setFontSize(16);
  doc.text(inv.shop || 'Invoice', left, 14);
  doc.setFont('helvetica', 'normal');
  doc.setFontSize(9);
  doc.text('TAX INVOICE', right, 14, { align: 'right' });

  doc.setTextColor(40, 40, 40);
  doc.setFontSize(10);
  doc.text(`Invoice no: ${inv.invoice_no}`, left, 38);
  doc.text(`Date: ${new Date(inv.createdAt).toLocaleDateString('en-IN')}`, right, 38, { align: 'right' });
  doc.text(`Bill to: ${inv.customer}`, left, 45);

  let y = 58;
  doc.setFont('helvetica', 'bold');
  doc.text('Item', left, y);
  doc.text('Qty', 84, y, { align: 'right' });
  doc.text('Rate', 108, y, { align: 'right' });
  doc.text('Amount', right, y, { align: 'right' });
  doc.setDrawColor(200, 200, 200);
  doc.line(left, y + 2, right, y + 2);
  doc.setFont('helvetica', 'normal');
  for (const item of inv.items) {
    y += 8;
    doc.text(item.name, left, y);
    doc.text(String(item.qty), 84, y, { align: 'right' });
    doc.text(inr(item.unit_price), 108, y, { align: 'right' });
    doc.text(inr(item.qty * item.unit_price), right, y, { align: 'right' });
  }
  y += 6;
  doc.line(left, y, right, y);
  y += 8;
  doc.setFont('helvetica', 'bold');
  doc.text('Total', 84, y, { align: 'right' });
  doc.text(inr(inv.total), right, y, { align: 'right' });

  doc.setFont('helvetica', 'normal');
  doc.setFontSize(8);
  doc.setTextColor(120, 120, 120);
  doc.text('Generated on this phone by Kriyanta. Thank you for your order!', left, 196);

  let url: string;
  try {
    url = URL.createObjectURL(doc.output('blob'));
  } catch {
    url = doc.output('datauristring');
  }
  cache.set(cacheKey(inv), url);
  return url;
}

/** URL of the PDF for an invoice in the world (renders it if needed, e.g. after a reload). */
export async function getInvoicePdfUrl(invoiceNo: string): Promise<string | undefined> {
  const inv = useWorld.getState().invoices.find((i) => i.invoice_no === invoiceNo);
  return inv ? renderInvoicePdf(inv) : undefined;
}
