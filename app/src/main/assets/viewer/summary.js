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

  if (window.ResizeObserver) new ResizeObserver(report).observe(document.body);
  report();
  draw().catch(function () {}).then(function () {
    ready = true;
    report();
  });
})();
