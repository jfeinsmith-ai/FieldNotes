// Summary viewer script. It reads nothing from the app and talks back only by setting the page title
// (its height) and by following fieldnotes: links (a ticked checkbox).
(function () {
  'use strict';
  var full = document.body.classList.contains('full');
  var ready = false;

  function report() {
    var height = Math.ceil(document.body.getBoundingClientRect().height);
    document.title = (ready ? 'ready:' : 'height:') + height;
  }

  document.addEventListener('change', function (event) {
    var box = event.target;
    if (!(box instanceof HTMLInputElement) || box.type !== 'checkbox' || !box.hasAttribute('data-line')) return;
    location.href = 'fieldnotes:toggle/' + box.getAttribute('data-line') + '/' + (box.checked ? '1' : '0');
  });

  function failed(figure, id) {
    var leftover = document.getElementById('d' + id);
    if (leftover) leftover.remove();
    var note = document.createElement('p');
    note.className = 'diagram-note';
    note.textContent = 'This diagram could not be drawn, so its text is shown instead.';
    figure.insertBefore(note, figure.firstChild);
  }

  async function draw() {
    var figures = document.querySelectorAll('figure.diagram');
    if (!figures.length || !window.mermaid) return;
    window.mermaid.initialize({
      startOnLoad: false,
      securityLevel: 'strict',
      theme: 'base',
      fontFamily: 'sans-serif',
      themeVariables: {
        primaryColor: '#e3ede4',
        primaryBorderColor: '#17392e',
        primaryTextColor: '#172c24',
        secondaryColor: '#f4f6ef',
        tertiaryColor: '#ffffff',
        lineColor: '#4d665a',
        fontFamily: 'sans-serif'
      },
      flowchart: { useMaxWidth: !full },
      mindmap: { useMaxWidth: !full },
      sequence: { useMaxWidth: !full },
      gantt: { useMaxWidth: !full }
    });
    for (var i = 0; i < figures.length; i++) {
      var figure = figures[i];
      var id = 'diagram-' + i;
      try {
        var result = await window.mermaid.render(id, figure.querySelector('.mermaid-source').textContent);
        var drawing = document.createElement('div');
        drawing.className = 'drawing';
        drawing.innerHTML = result.svg;
        figure.insertBefore(drawing, figure.firstChild);
        figure.classList.add('drawn');
      } catch (error) {
        failed(figure, id);
      }
      report();
    }
  }

  // Full screen: pinch or drag to move, +/- buttons to zoom, Fit to show the whole diagram again.
  function zoomable(figure) {
    var drawing = figure.querySelector('.drawing');
    var svg = drawing && drawing.querySelector('svg');
    if (!svg) return;
    var box = svg.viewBox && svg.viewBox.baseVal;
    var width = box && box.width ? box.width : svg.getBoundingClientRect().width;
    var height = box && box.height ? box.height : svg.getBoundingClientRect().height;
    svg.removeAttribute('style');
    svg.setAttribute('width', width);
    svg.setAttribute('height', height);
    var stage = document.createElement('div');
    stage.className = 'stage';
    var canvas = document.createElement('div');
    canvas.className = 'canvas';
    canvas.appendChild(svg);
    stage.appendChild(canvas);
    drawing.appendChild(stage);
    var scale = 1, x = 0, y = 0, fitScale = 1;
    var MIN = 0.05, MAX = 8;

    function apply() {
      canvas.style.transform = 'translate(' + x + 'px,' + y + 'px) scale(' + scale + ')';
    }
    function fit() {
      var w = stage.clientWidth, h = stage.clientHeight - 72;
      fitScale = Math.min(w / width, h / height) * 0.94;
      scale = fitScale;
      x = (w - width * scale) / 2;
      y = (h - height * scale) / 2;
      apply();
    }
    function zoomAt(factor, cx, cy) {
      var next = Math.min(MAX, Math.max(MIN, scale * factor));
      x = cx - (cx - x) * (next / scale);
      y = cy - (cy - y) * (next / scale);
      scale = next;
      apply();
    }
    function center() {
      return [stage.clientWidth / 2, (stage.clientHeight - 72) / 2];
    }

    var pointers = new Map(), last = null;
    function gesture() {
      var points = Array.from(pointers.values());
      if (points.length === 1) return { x: points[0].x, y: points[0].y, d: 0 };
      var a = points[0], b = points[1];
      return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, d: Math.hypot(a.x - b.x, a.y - b.y) };
    }
    stage.addEventListener('pointerdown', function (event) {
      stage.setPointerCapture(event.pointerId);
      pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
      last = gesture();
    });
    stage.addEventListener('pointermove', function (event) {
      if (!pointers.has(event.pointerId)) return;
      pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
      var now = gesture();
      if (last && now.d && last.d) zoomAt(now.d / last.d, now.x, now.y);
      x += now.x - last.x;
      y += now.y - last.y;
      apply();
      last = now;
    });
    function lift(event) {
      pointers.delete(event.pointerId);
      last = pointers.size ? gesture() : null;
    }
    stage.addEventListener('pointerup', lift);
    stage.addEventListener('pointercancel', lift);
    stage.addEventListener('wheel', function (event) {
      event.preventDefault();
      zoomAt(event.deltaY < 0 ? 1.15 : 1 / 1.15, event.clientX, event.clientY);
    }, { passive: false });

    var controls = document.createElement('div');
    controls.className = 'zoom';
    [['\u2212', 'Zoom out', function () { var c = center(); zoomAt(1 / 1.4, c[0], c[1]); }],
     ['Fit', 'Show the whole diagram', fit],
     ['+', 'Zoom in', function () { var c = center(); zoomAt(1.4, c[0], c[1]); }]].forEach(function (spec) {
      var button = document.createElement('button');
      button.type = 'button';
      button.textContent = spec[0];
      button.setAttribute('aria-label', spec[1]);
      if (spec[0] === 'Fit') button.className = 'fit';
      button.addEventListener('click', spec[2]);
      controls.appendChild(button);
    });
    document.body.appendChild(controls);
    window.addEventListener('resize', fit);
    fit();
  }

  if (window.ResizeObserver) new ResizeObserver(report).observe(document.body);
  report();
  draw().catch(function () {}).then(function () {
    if (full) {
      var figure = document.querySelector('figure.diagram.drawn');
      if (figure) zoomable(figure);
    }
    ready = true;
    report();
  });
})();
