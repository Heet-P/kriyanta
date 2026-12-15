import type { ActionId } from '../types';
import { aiClassify, aiExtract, ocrRead } from './ai';
import { add, catalogLookup, multiply, validateRequired } from './core';
import { appendRow, createEvent, findDuplicate, generateId, generateInvoice, prepareMessage, sendMessage } from './world';
import type { Connector } from './types';

/** One implementation per registry action. The engine can only dispatch through this table. */
export const CONNECTORS: Record<ActionId, Connector> = {
  'ai.extract': aiExtract,
  'ocr.read': ocrRead,
  'validate.required': validateRequired,
  'catalog.lookup': catalogLookup,
  'math.multiply': multiply,
  'math.add': add,
  'text.classify': aiClassify,
  'id.generate': generateId,
  'sheet.find_duplicate': findDuplicate,
  'sheet.append_row': appendRow,
  'invoice.generate': generateInvoice,
  'message.prepare': prepareMessage,
  'message.send': sendMessage,
  'calendar.create_event': createEvent,
};

export { getInvoicePdfUrl, renderInvoicePdf } from './invoice-pdf';
export { PermanentError } from './types';
export type { Connector, ConnectorContext, ConnectorResult } from './types';
