/*
 * Browser adaptation of Fluvetro / AndroidLiquidGlass optical programs and springs.
 * Copyright 2025 Kyant; native rendering and motion changes Copyright 2026 SandroX.
 * Licensed under Apache-2.0; see assets/optics/LICENSE.txt and NOTICE.txt.
 * This adaptation samples a controlled canvas, not an Android View or arbitrary DOM.
 */
(() => {
  'use strict';
  const recipe = JSON.parse(document.getElementById('glass-recipe').textContent);
  const clamp = (x, lo, hi) => Math.max(lo, Math.min(hi, x));
  class Spring {
    constructor(value, parameters) { Object.assign(this, parameters); this.snap(value); }
    snap(value) { this.value = this.target = value; this.velocity = 0; }
    running() { return Math.abs(this.value - this.target) > this.threshold || Math.abs(this.velocity) > this.threshold * 62.5; }
    step(seconds) {
      if (!this.running()) { this.snap(this.target); return; }
      const d = this.value - this.target, w = Math.sqrt(this.stiffness), decay = this.damping * w;
      if (this.damping < 1) {
        const wd = w * Math.sqrt(1 - this.damping ** 2), c = (this.velocity + decay * d) / wd;
        const e = Math.exp(-decay * seconds), co = Math.cos(wd * seconds), si = Math.sin(wd * seconds);
        this.value = this.target + e * (d * co + c * si);
        this.velocity = e * (-decay * (d * co + c * si) - d * wd * si + c * wd * co);
      } else {
        const c = this.velocity + w * d, e = Math.exp(-w * seconds);
        this.value = this.target + (d + c * seconds) * e;
        this.velocity = (c - w * (d + c * seconds)) * e;
      }
      if (!this.running()) this.snap(this.target);
    }
  }

  const vertex = `attribute vec2 a_position;
    varying vec2 v_uv;
    void main() { v_uv = (a_position + 1.0) * 0.5; gl_Position = vec4(a_position, 0.0, 1.0); }`;
  const header = `precision highp float; varying vec2 v_uv;`;
  const downsample = header + `
    uniform sampler2D u_source;
    uniform vec2 u_step;
    void main() {
      vec4 color = vec4(0.0);
      for (int y=-1; y<=1; y++) for (int x=-1; x<=1; x++)
        color += texture2D(u_source, clamp(v_uv + vec2(float(x),float(y))*u_step, vec2(0.0),vec2(1.0)));
      gl_FragColor = color / 9.0;
    }`;
  const blur = header + `
    uniform sampler2D u_source;
    uniform vec2 u_step;
    void main() {
      vec4 color = vec4(0.0); float total = 0.0;
      for (int i = -12; i <= 12; i++) {
        float n = float(i), weight = exp(-n * n / 32.0);
        color += texture2D(u_source, clamp(v_uv + u_step * n, vec2(0.0), vec2(1.0))) * weight;
        total += weight;
      }
      gl_FragColor = color / total;
    }`;
  const f = number => Number(number).toFixed(6);
  const rgb = hex => 'vec3(' + [1,3,5].map(i => f(parseInt(hex.slice(i,i+2),16)/255)).join(',') + ')';
  const optical = header + `
    uniform sampler2D u_source, u_blur;
    uniform vec2 u_size, u_lensScale;
    uniform vec4 u_bar;
    uniform float u_position, u_press, u_glow, u_panel, u_dark;
    vec2 uv(vec2 p) { return clamp(vec2(p.x / u_size.x, 1.0 - p.y / u_size.y), vec2(0.0), vec2(1.0)); }
    vec2 safeUnit(vec2 v) { return v / max(length(v), 0.0001); }
    float rounded(vec2 p, vec2 halfSize, float radius) {
      vec2 q = abs(p) - (halfSize - radius);
      return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
    }
    vec2 gradient(vec2 p, vec2 halfSize, float radius) {
      vec2 q = abs(p) - (halfSize - radius);
      if (q.x >= 0.0 || q.y >= 0.0) return sign(p) * safeUnit(max(q, 0.0));
      float stepX = step(q.y, q.x);
      return sign(p) * vec2(stepX, 1.0 - stepX);
    }
    vec2 bend(vec2 p, vec2 center, vec2 halfSize, float radius, float band, float amount) {
      if (band < 0.001) return vec2(0.0);
      vec2 local = p - center;
      float sd = min(rounded(local, halfSize, radius), 0.0);
      if (-sd >= band) return vec2(0.0);
      float t = clamp(1.0 + sd / band, 0.0, 1.0);
      float d = (1.0 - sqrt(max(0.0, 1.0 - t*t))) * -amount;
      float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
      return d * safeUnit(gradient(local, halfSize, gradRadius));
    }
    float edgeLight(vec2 p, vec2 halfSize, float radius) {
      vec2 grad = gradient(p, halfSize, min(radius * 1.5, min(halfSize.x, halfSize.y)));
      vec2 light = vec2(cos(${f(recipe.light.angle*Math.PI/180)}), sin(${f(recipe.light.angle*Math.PI/180)}));
      return abs(dot(grad, light));
    }
    vec3 vibrant(vec3 c) {
      return clamp(vec3(dot(c, vec3(1.3935,-.3575,-.036)), dot(c, vec3(-.1065,1.1425,-.036)), dot(c, vec3(-.1065,-.3575,1.464))), 0.0, 1.0);
    }
    vec3 bodyAt(vec2 p) {
      vec3 raw = texture2D(u_source, uv(p)).rgb;
      float scale = 1.0 + ${f(recipe.body.pressGrowth)} / u_bar.z * u_press;
      vec2 halfSize = u_bar.zw * .5 * scale;
      vec2 center = u_bar.xy + u_bar.zw * .5 + vec2(u_panel, 0.0);
      vec2 local = p - center;
      float radius = halfSize.y;
      float sd = rounded(local, halfSize, radius);
      float mask = 1.0 - smoothstep(-.65, .65, sd);
      float shadowDistance = max(rounded(local - vec2(0.0, ${f(recipe.shadow.offsetY)}), halfSize, radius), 0.0);
      float shadow = exp(-shadowDistance * shadowDistance / ${f(2*(recipe.shadow.blur/2)**2)}) * ${f(recipe.shadow.opacity)};
      raw *= 1.0 - shadow * (1.0 - mask);
      if (sd > 1.5) return raw;
      vec2 shift = bend(p, center, halfSize, radius, ${f(recipe.body.band)}, ${f(recipe.body.refraction)});
      vec3 c = vibrant(texture2D(u_blur, uv(p + shift)).rgb);
      c = mix(c, mix(${rgb(recipe.body.lightTint)}, ${rgb(recipe.body.darkTint)}, u_dark), ${f(recipe.body.tint)});
      vec2 lightCenter = vec2(u_bar.x + ${f(recipe.body.inset)} + (u_position + .5) * (u_bar.z - ${f(recipe.body.inset*2)}) / 4.0 + u_panel, center.y);
      float glowRadius = u_bar.w * 1.5;
      float glow = 1.0 - smoothstep(glowRadius*.5, glowRadius, distance(p, lightCenter));
      // Keep bright environments from clipping to a featureless white press state.
      // This highlight shoulder is an explicit browser adaptation of native PLUS.
      vec3 headroom = 1.0 - smoothstep(vec3(${f(recipe.browser.pressHighlightShoulder)}),vec3(1.0),c);
      c += (${f(recipe.light.ambientPress)} + ${f(recipe.light.localPress)} * glow) * u_glow * headroom;
      float edge = (1.0 - smoothstep(.2, 1.25, abs(sd))) * edgeLight(local, halfSize, radius);
      return mix(raw, c, mask) + edge * ${f(recipe.light.edgeOpacity)};
    }
    vec3 dispersed(vec2 p, vec2 shift, vec2 dispersion) {
      vec3 red = bodyAt(p + shift + dispersion);
      vec3 orange = bodyAt(p + shift + dispersion * (2.0/3.0));
      vec3 yellow = bodyAt(p + shift + dispersion * (1.0/3.0));
      vec3 green = bodyAt(p + shift);
      vec3 cyan = bodyAt(p + shift - dispersion * (1.0/3.0));
      vec3 blue = bodyAt(p + shift - dispersion * (2.0/3.0));
      vec3 purple = bodyAt(p + shift - dispersion);
      return vec3((red.r + orange.r + yellow.r) / 3.5 + purple.r / 7.0,
                  orange.g / 7.0 + (yellow.g + green.g + cyan.g) / 3.5,
                  (cyan.b + blue.b + purple.b) / 3.0);
    }
    void main() {
      vec2 p = vec2(v_uv.x * u_size.x, (1.0 - v_uv.y) * u_size.y);
      vec3 color = bodyAt(p);
      float slot = (u_bar.z - ${f(recipe.body.inset*2)}) / 4.0;
      vec2 halfSize = vec2(slot, u_bar.w - ${f(recipe.body.inset*2)}) * .5 * u_lensScale;
      vec2 center = vec2(u_bar.x + ${f(recipe.body.inset)} + (u_position + .5) * slot + u_panel, u_bar.y + u_bar.w * .5);
      center.x = clamp(center.x, halfSize.x + 1.0, u_size.x - halfSize.x - 1.0);
      float radius = min(halfSize.x, halfSize.y);
      vec2 local = p - center;
      float sd = rounded(local, halfSize, radius);
      float lensShadowDistance = max(rounded(local - vec2(0.0, ${f(recipe.shadow.offsetY)}), halfSize, radius),0.0);
      color *= 1.0 - exp(-lensShadowDistance*lensShadowDistance/${f(2*(recipe.shadow.blur/2)**2)}) * ${f(recipe.shadow.opacity)} * u_press * smoothstep(-.65,.65,sd);
      if (sd < 1.5) {
        vec2 shift = bend(p, center, halfSize, radius, ${f(recipe.lens.band)} * u_press, ${f(recipe.lens.refraction)} * u_press);
        float intensity = local.x * local.y / max(halfSize.x * halfSize.y, .001);
        vec3 lens = u_press > .001 ? dispersed(p, shift, shift * intensity) : color;
        lens = mix(lens, vec3(u_dark), ${f(recipe.lens.restTint)} * (1.0-u_press));
        lens *= 1.0 - ${f(recipe.lens.pressedTint)} * u_press;
        float insideEdge = 1.0 - smoothstep(0.0, ${f(recipe.lens.innerShadow)}, -sd);
        lens *= 1.0 - .15 * u_press * insideEdge * smoothstep(-radius, radius, local.y);
        color = mix(color, lens, 1.0-smoothstep(-.65,.65,sd));
        float edge = (1.0-smoothstep(.15,1.15,abs(sd))) * edgeLight(local,halfSize,radius);
        color += edge * ${f(recipe.light.edgeOpacity)} * u_press;
      }
      gl_FragColor = vec4(clamp(color,0.0,1.0),1.0);
    }`;

  class Renderer {
    constructor(canvas, dark) {
      this.canvas = canvas; this.dark = dark;
      const gl = canvas.getContext('webgl', {alpha:false, antialias:false, depth:false, stencil:false, preserveDrawingBuffer:false, powerPreference:'low-power'});
      if (!gl) throw new Error('此浏览器未能提供 WebGL，当前显示实底。');
      this.gl = gl; this.textures = []; this.programs = []; this.frames = [];
      try {
        this.downProgram = this.program(downsample); this.blurProgram = this.program(blur); this.opticalProgram = this.program(optical);
        this.quad = gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER,this.quad);
        gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,1,-1,-1,1,-1,1,1,-1,1,1]),gl.STATIC_DRAW);
        this.source = this.texture(); this.low = this.texture(); this.ping = this.texture(); this.soft = this.texture();
        this.lowFrame = this.frame(this.low); this.pingFrame = this.frame(this.ping); this.softFrame = this.frame(this.soft);
      } catch (error) { this.dispose(); throw error; }
    }
    program(fragment) {
      const gl = this.gl, shaders = [];
      let program;
      try {
        for (const [kind,source] of [[gl.VERTEX_SHADER,vertex],[gl.FRAGMENT_SHADER,fragment]]) {
          const shader = gl.createShader(kind); shaders.push(shader); gl.shaderSource(shader,source); gl.compileShader(shader);
          if (!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) throw new Error('光学程序编译失败：' + gl.getShaderInfoLog(shader));
        }
        program = gl.createProgram(); shaders.forEach(shader => gl.attachShader(program,shader)); gl.linkProgram(program);
        if (!gl.getProgramParameter(program,gl.LINK_STATUS)) throw new Error('光学程序连接失败：' + gl.getProgramInfoLog(program));
        this.programs.push(program);
        const uniform = Object.fromEntries([...new Set([...fragment.matchAll(/\bu_\w+/g)].map(x => x[0]))].map(name => [name,gl.getUniformLocation(program,name)]));
        return {program, uniform, attribute:gl.getAttribLocation(program,'a_position')};
      } catch (error) { if (program) gl.deleteProgram(program); throw error; }
      finally { shaders.forEach(shader => gl.deleteShader(shader)); }
    }
    texture() {
      const gl = this.gl, texture = gl.createTexture(); this.textures.push(texture); gl.bindTexture(gl.TEXTURE_2D,texture);
      gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MIN_FILTER,gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_MAG_FILTER,gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_S,gl.CLAMP_TO_EDGE); gl.texParameteri(gl.TEXTURE_2D,gl.TEXTURE_WRAP_T,gl.CLAMP_TO_EDGE);
      return texture;
    }
    frame(texture) {
      const gl = this.gl, frame = gl.createFramebuffer(); this.frames.push(frame); gl.bindFramebuffer(gl.FRAMEBUFFER,frame);
      gl.framebufferTexture2D(gl.FRAMEBUFFER,gl.COLOR_ATTACHMENT0,gl.TEXTURE_2D,texture,0); return frame;
    }
    use(program) {
      const gl = this.gl; gl.useProgram(program.program); gl.bindBuffer(gl.ARRAY_BUFFER,this.quad);
      gl.enableVertexAttribArray(program.attribute); gl.vertexAttribPointer(program.attribute,2,gl.FLOAT,false,0,0);
      return program.uniform;
    }
    bind(texture, unit) { const gl=this.gl; gl.activeTexture(gl.TEXTURE0+unit); gl.bindTexture(gl.TEXTURE_2D,texture); }
    update(source, width, height, bar) {
      const gl=this.gl; this.width=width; this.height=height; this.bar=bar;
      if (this.canvas.width!==source.width || this.canvas.height!==source.height) { this.canvas.width=source.width; this.canvas.height=source.height; }
      this.bind(this.source,0); gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL,true);
      gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,gl.RGBA,gl.UNSIGNED_BYTE,source);
      const w=Math.ceil(width/2), h=Math.ceil(height/2);
      if (this.blurWidth!==w || this.blurHeight!==h) {
        for (const texture of [this.low,this.ping,this.soft]) { this.bind(texture,0); gl.texImage2D(gl.TEXTURE_2D,0,gl.RGBA,w,h,0,gl.RGBA,gl.UNSIGNED_BYTE,null); }
        this.blurWidth=w; this.blurHeight=h;
      }
      // Filter before reducing resolution. Wide, sparse taps on the full-size
      // texture would turn fine type and rules into visible comb-like repetitions.
      const down=this.use(this.downProgram);this.bind(this.source,0);
      gl.uniform1i(down.u_source,0);gl.uniform2f(down.u_step,2/3/width,2/3/height);
      gl.bindFramebuffer(gl.FRAMEBUFFER,this.lowFrame);gl.viewport(0,0,w,h);
      if (gl.checkFramebufferStatus(gl.FRAMEBUFFER)!==gl.FRAMEBUFFER_COMPLETE) throw new Error('背景缩采样缓冲区不可用，当前显示实底。');
      gl.drawArrays(gl.TRIANGLES,0,6);
      const u=this.use(this.blurProgram); gl.uniform1i(u.u_source,0); gl.viewport(0,0,w,h);
      for (const [target,input,step] of [[this.pingFrame,this.low,[recipe.body.blur/4/width,0]],[this.softFrame,this.ping,[0,recipe.body.blur/4/height]]]) {
        gl.bindFramebuffer(gl.FRAMEBUFFER,target);
        if (gl.checkFramebufferStatus(gl.FRAMEBUFFER)!==gl.FRAMEBUFFER_COMPLETE) throw new Error('背景采样缓冲区不可用，当前显示实底。');
        this.bind(input,0); gl.uniform2fv(u.u_step,step); gl.drawArrays(gl.TRIANGLES,0,6);
      }
      gl.bindFramebuffer(gl.FRAMEBUFFER,null);
      this.check();
    }
    draw(motion) {
      const gl=this.gl; if (gl.isContextLost()) throw new Error('图形上下文暂时中断，当前显示实底。');
      const u=this.use(this.opticalProgram); gl.bindFramebuffer(gl.FRAMEBUFFER,null); gl.viewport(0,0,this.canvas.width,this.canvas.height);
      this.bind(this.source,0); this.bind(this.soft,1); gl.uniform1i(u.u_source,0); gl.uniform1i(u.u_blur,1);
      gl.uniform2f(u.u_size,this.width,this.height); gl.uniform4fv(u.u_bar,this.bar);
      gl.uniform1f(u.u_dark,this.dark?1:0); gl.uniform1f(u.u_position,motion.position.value);
      gl.uniform1f(u.u_press,clamp(motion.press.value,0,1)); gl.uniform1f(u.u_glow,clamp(motion.glow.value,0,1));
      const fraction=clamp(motion.panel.value/this.bar[2],-1,1), offset=4*Math.sign(fraction)*(1-(1-Math.abs(fraction))**3);
      gl.uniform1f(u.u_panel,offset);
      gl.uniform2f(u.u_lensScale,motion.scaleX.value/(1-clamp(motion.speed.value/10*.75,-.2,.2)),motion.scaleY.value*(1-clamp(motion.speed.value/10*.25,-.2,.2)));
      gl.drawArrays(gl.TRIANGLES,0,6);
    }
    check() { const code=this.gl.getError(); if (code!==this.gl.NO_ERROR) throw new Error('光学渲染失败（WebGL '+code+'），当前显示实底。'); }
    dispose() {
      const gl=this.gl; if (!gl) return;
      this.textures.forEach(t=>gl.deleteTexture(t)); this.frames.forEach(t=>gl.deleteFramebuffer(t)); this.programs.forEach(p=>gl.deleteProgram(p));
      if (this.quad) gl.deleteBuffer(this.quad);
      this.textures=[]; this.frames=[]; this.programs=[];
    }
  }
  window.GlassOptics=Object.freeze({recipe,Spring,Renderer,clamp});
})();
