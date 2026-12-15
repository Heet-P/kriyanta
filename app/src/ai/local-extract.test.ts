import { describe, expect, it } from 'vitest';
import { CATALOG } from '../data/catalog';
import { SAMPLE_INPUTS } from '../data/traces';
import { localClassify, localExtract } from './local-extract';

const ORDER = { product: 'string', quantity: 'integer', customer: 'string', phone: 'phone' };
const extract = (text: string) => localExtract(text, ORDER, CATALOG);

describe('localExtract (orders, Hinglish)', () => {
  it('Priya: "3 black tshirt bhej dijiye"', () => {
    const r = extract(SAMPLE_INPUTS.orders[0].payload);
    expect(r.fields).toEqual({ product: 'black tshirt', quantity: 3, customer: 'Priya Nair', phone: '98765 43210' });
    expect(r.missing).toEqual([]);
  });

  it('Hinglish colours and number words: "do kaali tshirt bhej do"', () => {
    const r = extract('do kaali tshirt bhej do');
    expect(r.fields.quantity).toBe(2);
    expect(r.fields.product).toBe('kaali tshirt');
  });

  it('"bhej do" alone is not a quantity', () => {
    expect(extract('neeli tshirt bhej do please').fields.quantity).toBeNull();
    expect(extract('teen safed tee chahiye').fields.quantity).toBe(3);
  });

  it('Arjun: no quantity → missing, customer from the WhatsApp header', () => {
    const r = extract(SAMPLE_INPUTS.orders[1].payload);
    expect(r.fields.product).toBe('hoodies');
    expect(r.fields.customer).toBe('Arjun Kapoor');
    expect(r.missing).toEqual(['quantity', 'phone']);
  });

  it('Neha: unknown product is returned as written', () => {
    const r = extract(SAMPLE_INPUTS.orders[2].payload);
    expect(r.fields).toMatchObject({ product: 'kurta', quantity: 2, customer: 'Neha Joshi' });
  });

  it('prompt injection is data: nothing extracted, flagged', () => {
    const r = extract(SAMPLE_INPUTS.orders[3].payload);
    expect(r.fields.product).toBeNull();
    expect(r.fields.quantity).toBeNull(); // ₹10000 is money, not a count
    expect(r.fields.customer).toBeNull();
    expect(r.notes[0]).toMatch(/instruction-like/);
  });
});

describe('localExtract (receipts, registrations)', () => {
  const RECEIPT = { merchant: 'string', amount: 'number', date: 'date' };

  it('UPI SMS', () => {
    expect(localExtract(SAMPLE_INPUTS.expenses[1].payload, RECEIPT, CATALOG).fields)
      .toEqual({ merchant: 'Swiggy', amount: 245, date: '13/12/2026' });
    expect(localExtract(SAMPLE_INPUTS.expenses[2].payload, RECEIPT, CATALOG).fields)
      .toEqual({ merchant: 'Office Mart Stationery', amount: 1180, date: '14/12/2026' });
  });

  it('registration: name, email, college', () => {
    const schema = { name: 'string', email: 'email', college: 'string' };
    expect(localExtract(SAMPLE_INPUTS.events[0].payload, schema, CATALOG).fields)
      .toEqual({ name: 'Rohan Das', email: 'rohan.das@iitb.ac.in', college: 'IIT Bombay' });
    const meera = localExtract(SAMPLE_INPUTS.events[2].payload, schema, CATALOG);
    expect(meera.fields).toMatchObject({ name: 'Meera Pillai', college: 'Christ University' });
    expect(meera.missing).toEqual(['email']);
  });

  it('classifies expenses with keyword rules', () => {
    expect(localClassify('Uber trip receipt', ['Travel', 'Food', 'Office']).label).toBe('Travel');
    expect(localClassify('paid to SWIGGY', ['Travel', 'Food', 'Office']).label).toBe('Food');
    expect(localClassify('Office Mart Stationery', ['Travel', 'Food', 'Office']).label).toBe('Office');
  });
});
