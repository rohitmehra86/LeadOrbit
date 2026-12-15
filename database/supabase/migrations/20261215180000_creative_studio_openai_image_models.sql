-- Current OpenAI Images API models (gpt-image-1 shut down 2026-10-23).
INSERT INTO lo_ai_model_capabilities
  (id, provider, model_id, display_name, text_generation, vision, image_generation, image_editing, structured_outputs)
VALUES
  ('cap_openai_gptimage25_sunburst', 'openai', 'gpt-image-2.5-sunburst', 'GPT Image 2.5 Sunburst', false, false, true, true, false),
  ('cap_openai_gptimage25_flare', 'openai', 'gpt-image-2.5-flare', 'GPT Image 2.5 Flare', false, false, true, true, false)
ON CONFLICT (id) DO UPDATE SET
  display_name = EXCLUDED.display_name,
  image_generation = EXCLUDED.image_generation,
  image_editing = EXCLUDED.image_editing;
