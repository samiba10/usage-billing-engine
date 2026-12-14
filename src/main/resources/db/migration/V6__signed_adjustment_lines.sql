-- Adjustment lines carry deltas: quantity and amount are signed (a negative amount is a credit). V5 required
-- quantity >= 0 on every document line; an invoice line still always has quantity >= 0, but that can no longer
-- be a column check because the document type lives on `documents`.
alter table document_lines drop constraint document_lines_quantity_check;
