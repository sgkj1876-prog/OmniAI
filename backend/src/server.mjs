import 'dotenv/config';
import express from 'express';
import cors from 'cors';
import multer from 'multer';
import fs from 'node:fs/promises';
import path from 'node:path';
import { v4 as uuid } from 'uuid';
import OpenAI from 'openai';
import Anthropic from '@anthropic-ai/sdk';
import { GoogleGenAI } from '@google/genai';

const app = express();
const upload = multer({ limits: { fileSize: 20 * 1024 * 1024 } });
const PORT = Number(process.env.PORT || 8080);
const DATA_DIR = process.env.DATA_DIR || './data';
const DB_FILE = path.join(DATA_DIR, 'usage.json');
await fs.mkdir(DATA_DIR, { recursive: true });

app.use(cors({ origin: process.env.CORS_ORIGIN || '*' }));
app.use(express.json({ limit: '25mb' }));

const clients = {
  openai: process.env.OPENAI_API_KEY ? new OpenAI({ apiKey: process.env.OPENAI_API_KEY }) : null,
  anthropic: process.env.ANTHROPIC_API_KEY ? new Anthropic({ apiKey: process.env.ANTHROPIC_API_KEY }) : null,
  gemini: process.env.GEMINI_API_KEY ? new GoogleGenAI({ apiKey: process.env.GEMINI_API_KEY }) : null,
  deepseek: process.env.DEEPSEEK_API_KEY ? new OpenAI({ apiKey: process.env.DEEPSEEK_API_KEY, baseURL: 'https://api.deepseek.com' }) : null
};

async function readDb() { try { return JSON.parse(await fs.readFile(DB_FILE, 'utf8')); } catch { return {}; } }
async function writeDb(db) { await fs.writeFile(DB_FILE, JSON.stringify(db, null, 2)); }
function windowStart() { return Date.now(); }
async function usageFor(userId) {
  const db = await readDb();
  const u = db[userId] || { code: 0, video: 0, resetAt: windowStart() + 86400000 };
  if (Date.now() >= u.resetAt) { u.code = 0; u.video = 0; u.resetAt = windowStart() + 86400000; db[userId] = u; await writeDb(db); }
  return u;
}
async function consume(userId, kind) {
  const db = await readDb();
  const u = db[userId] || { code: 0, video: 0, resetAt: windowStart() + 86400000 };
  if (Date.now() >= u.resetAt) { u.code = 0; u.video = 0; u.resetAt = windowStart() + 86400000; }
  const max = kind === 'code' ? 70 : 50;
  if (u[kind] >= max) { const e = new Error(`${kind} quota exhausted`); e.status = 429; throw e; }
  u[kind] += 1; db[userId] = u; await writeDb(db); return u;
}
function userId(req) { return String(req.header('X-OmniAI-User') || 'anonymous'); }

app.get('/health', (_, res) => res.json({ ok: true, app: 'OmniAI' }));
app.get('/v1/usage', async (req, res) => {
  const u = await usageFor(userId(req));
  res.json({ codeRemaining: Math.max(0,70-u.code), videoRemaining: Math.max(0,50-u.video), resetAt: u.resetAt });
});

function textFromOpenAI(r) { return r.output_text || r.output?.flatMap(x => x.content || []).map(x => x.text).filter(Boolean).join('') || ''; }
async function chatOpenAI(messages, model) {
  const input = messages.map(m => ({ role: m.role, content: m.content }));
  const r = await clients.openai.responses.create({ model: model || process.env.OPENAI_CHAT_MODEL || 'gpt-5', input, store: false });
  return textFromOpenAI(r);
}
async function chatDeepSeek(messages, model) {
  const r = await clients.deepseek.chat.completions.create({ model: model || process.env.DEEPSEEK_MODEL || 'deepseek-v4-flash', messages, stream:false });
  return r.choices?.[0]?.message?.content || '';
}
async function chatAnthropic(messages, model) {
  const system = messages.find(m => m.role === 'system')?.content;
  const ms = messages.filter(m => m.role !== 'system').map(m => ({ role: m.role === 'assistant' ? 'assistant' : 'user', content: m.content }));
  const r = await clients.anthropic.messages.create({ model: model || process.env.ANTHROPIC_MODEL || 'claude-sonnet-4-5', max_tokens: 4096, ...(system ? {system} : {}), messages: ms });
  return r.content?.filter(x => x.type === 'text').map(x => x.text).join('') || '';
}
async function chatGemini(messages, model) {
  const contents = messages.filter(m => m.role !== 'system').map(m => ({ role: m.role === 'assistant' ? 'model' : 'user', parts: [{ text: String(m.content) }] }));
  const r = await clients.gemini.models.generateContent({ model: model || process.env.GEMINI_CHAT_MODEL || 'gemini-3.1-flash-preview', contents });
  return r.text || '';
}

app.post('/v1/chat', async (req,res) => {
  try {
    const { provider='gemini', model, messages=[] } = req.body;
    if (!messages.length) return res.status(400).json({error:'messages required'});
    if (!clients[provider]) return res.status(503).json({error:`Provider ${provider} is not configured`});
    let text='';
    if(provider==='openai') text=await chatOpenAI(messages,model);
    else if(provider==='anthropic') text=await chatAnthropic(messages,model);
    else if(provider==='deepseek') text=await chatDeepSeek(messages,model);
    else text=await chatGemini(messages,model);
    res.json({ text, provider });
  } catch(e) { res.status(e.status||500).json({error:e.message||'AI request failed'}); }
});

app.post('/v1/code', async (req,res) => {
  try {
    const u = await consume(userId(req),'code');
    const { language='python', request='', provider='deepseek' } = req.body;
    if(!request.trim()) return res.status(400).json({error:'request required'});
    const system = `You are OmniAI Code Studio. Generate a complete, maintainable ${language} project or tool requested by the user. Include filenames, dependencies, setup, tests when useful, and secure coding practices. Do not execute code. Return code and concise instructions.`;
    const messages=[{role:'system',content:system},{role:'user',content:request}];
    let text;
    if(provider==='openai' && clients.openai) text=await chatOpenAI(messages);
    else if(provider==='anthropic' && clients.anthropic) text=await chatAnthropic(messages);
    else if(provider==='gemini' && clients.gemini) text=await chatGemini(messages);
    else if(clients.deepseek) text=await chatDeepSeek(messages);
    else return res.status(503).json({error:'No code provider configured'});
    res.json({text, remaining:70-u.code});
  } catch(e) { res.status(e.status||500).json({error:e.message||'Code generation failed'}); }
});

app.post('/v1/image', async (req,res) => {
  try {
    const { prompt, provider='openai' } = req.body;
    if(!prompt) return res.status(400).json({error:'prompt required'});
    if(provider==='openai' && clients.openai) {
      const r=await clients.openai.images.generate({model:process.env.OPENAI_IMAGE_MODEL||'gpt-image-1', prompt, size:'1024x1024'});
      return res.json({provider:'openai', imageBase64:r.data?.[0]?.b64_json || null});
    }
    if(clients.gemini) {
      const r=await clients.gemini.models.generateContent({model:process.env.GEMINI_IMAGE_MODEL||'gemini-3.1-flash-image-preview', contents:prompt});
      const part=r.candidates?.[0]?.content?.parts?.find(p=>p.inlineData);
      return res.json({provider:'gemini', imageBase64:part?.inlineData?.data || null, mimeType:part?.inlineData?.mimeType || 'image/png'});
    }
    return res.status(503).json({error:'No image provider configured'});
  } catch(e) { res.status(500).json({error:e.message||'Image generation failed'}); }
});

app.post('/v1/chat/upload', upload.single('file'), async (req,res) => {
  try {
    if(!req.file) return res.status(400).json({error:'file required'});
    if(!clients.openai && !clients.gemini) return res.status(503).json({error:'No multimodal provider configured'});
    const prompt=req.body.prompt || 'Analyze this file and answer the user.';
    const b64=req.file.buffer.toString('base64');
    if(clients.openai) {
      const content=[{type:'input_text',text:prompt}];
      if(req.file.mimetype.startsWith('image/')) content.push({type:'input_image',image_url:`data:${req.file.mimetype};base64,${b64}`});
      else content.push({type:'input_file',filename:req.file.originalname,file_data:`data:${req.file.mimetype};base64,${b64}`});
      const r=await clients.openai.responses.create({model:process.env.OPENAI_CHAT_MODEL||'gpt-5',input:[{role:'user',content}],store:false});
      return res.json({text:textFromOpenAI(r),provider:'openai'});
    }
    const r=await clients.gemini.models.generateContent({model:process.env.GEMINI_CHAT_MODEL||'gemini-3.1-flash-preview',contents:[{role:'user',parts:[{text:prompt},{inlineData:{mimeType:req.file.mimetype,data:b64}}]}]});
    res.json({text:r.text||'',provider:'gemini'});
  } catch(e) { res.status(500).json({error:e.message||'Upload failed'}); }
});

async function generateVeoClip(prompt, outFile) {
  const ai=clients.gemini;
  let op=await ai.models.generateVideos({model:process.env.GEMINI_VIDEO_MODEL||'veo-3.1-generate-preview',prompt,config:{aspectRatio:'16:9',resolution:'720p'}});
  while(!op.done){ await new Promise(r=>setTimeout(r,10000)); op=await ai.operations.getVideosOperation({operation:op}); }
  const video=op.response?.generatedVideos?.[0]?.video;
  if(!video) throw new Error('Veo returned no video');
  await ai.files.download({file:video,downloadPath:outFile});
}

app.post('/v1/video', async (req,res) => {
  try {
    const {prompt, seconds=30}=req.body;
    if(!prompt) return res.status(400).json({error:'prompt required'});
    const duration=Math.min(60,Math.max(30,Number(seconds)||30));
    const u=await consume(userId(req),'video');
    if(!clients.gemini) return res.status(503).json({error:'Gemini/Veo is not configured'});
    // Veo currently returns short clips; OmniAI assembles multiple generated clips into one 30–60s result.
    const count=Math.ceil(duration/8);
    const dir=path.join(DATA_DIR,'videos',userId(req),uuid()); await fs.mkdir(dir,{recursive:true});
    const files=[];
    for(let i=0;i<count;i++){ const f=path.join(dir,`part-${i}.mp4`); await generateVeoClip(`${prompt}. This is segment ${i+1} of ${count}; keep visual identity and continuity with the previous segment.`,f); files.push(f); }
    const list=path.join(dir,'concat.txt'); await fs.writeFile(list,files.map(f=>`file '${f.replaceAll("'","'\\''")}'`).join('\n'));
    const out=path.join(dir,'omniai.mp4');
    const { execFile } = await import('node:child_process');
    await new Promise((resolve,reject)=>execFile('ffmpeg',['-y','-f','concat','-safe','0','-i',list,'-t',String(duration),'-c','copy',out],e=>e?reject(e):resolve()));
    res.json({message:'Video ready',duration,remaining:50-u.video,file:`/media/${encodeURIComponent(path.relative(DATA_DIR,out))}`});
  } catch(e) { res.status(e.status||500).json({error:e.message||'Video generation failed'}); }
});
app.use('/media', express.static(DATA_DIR));

app.listen(PORT,()=>console.log(`OmniAI backend listening on :${PORT}`));
