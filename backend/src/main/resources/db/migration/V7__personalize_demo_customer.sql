-- Personalize the existing demo fixture without altering applied migration history.
-- The real Google-authenticated account and its email are left unchanged.
UPDATE users
SET name = 'Yash Shinde', email = 'yash@florafusion.com'
WHERE id = '22222222-2222-2222-2222-222222222222'
  AND email = 'srushti@florafusion.com'
  AND name = 'Srushti Kale'
  AND NOT EXISTS (SELECT 1 FROM users WHERE email = 'yash@florafusion.com');
