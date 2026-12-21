"""Stage reviewed cover study pages without rewriting input PDFs."""
from copy import deepcopy


def stage_cover_completions(base, answers, source, cover):
    """Append original cover pages to an in-memory source index, retaining origin.

    Review selectors use {"input": "cover", "page": 3}. Integers still refer
    to the uploaded interior. Internal appended indices are never owner answers.
    """
    current_cover = answers.get('current_week_cover')
    if not current_cover and not any(isinstance(v, dict) for v in answers.get('previous_week', {}).values()):
        return deepcopy(base), deepcopy(answers), {}
    for key in ('source_sha256', 'cover_sha256'):
        if answers.get(key) != base[key]:
            raise ValueError('Cover-page review belongs to different input PDFs')
    selected = set()
    if current_cover:
        selector = current_cover.get('gemara_sunday') if isinstance(current_cover, dict) else None
        page = selector.get('page') if isinstance(selector, dict) else None
        if (not isinstance(current_cover, dict) or set(current_cover) != {'gemara_sunday'}
                or not isinstance(selector, dict)
                or set(selector) != {'input', 'page'} or selector['input'] != 'cover'
                or type(page) is not int or not 1 < page < len(cover)):
            raise ValueError('Invalid current-week Gemara cover selector')
        selected.add(page)
        review = answers.get('gemara_review')
        if review is not None:
            sunday = next((row for row in review.get('day_runs', [])
                           if row.get('day_id') == 'sunday'), None)
            if sunday is None or sunday.get('source_pages', [None])[0] != selector:
                raise ValueError('Reviewed Sunday Gemara run must begin with the cover page')
    previous_selectors = []
    for topic, value in answers.get('previous_week', {}).items():
        if not isinstance(value, dict):
            continue
        n = value.get('page')
        if (set(value) != {'input', 'page'} or value['input'] != 'cover'
                or isinstance(n, bool) or not isinstance(n, int)
                or not 1 < n < len(cover)):
            raise ValueError('Invalid reviewed cover completion selector')
        if n in selected:
            raise ValueError('Cover completion page has conflicting owners')
        selected.add(n)
        previous_selectors.append((topic, n))

    staged_base, resolved = deepcopy(base), deepcopy(answers)
    origins = {}
    if current_cover:
        index = len(source) + 1
        source.insert_pdf(cover, from_page=page - 1, to_page=page - 1)
        origins[index] = {'input': 'cover', 'page': page, 'topic_id': 'gemara',
                          'day_id': 'sunday', 'week_offset': 0}
        staged_base['day_pages']['יום ראשון'].insert(0, index)
        staged_base['current_cover_index'] = index
        staged_base['source_reading_order'] = [index, *range(1, index)]
        if resolved.get('gemara_review') is not None:
            sunday = next(row for row in resolved['gemara_review']['day_runs']
                          if row['day_id'] == 'sunday')
            sunday['source_pages'][0] = index
    for topic, n in previous_selectors:
        index = len(source) + 1
        source.insert_pdf(cover, from_page=n - 1, to_page=n - 1)
        origins[index] = {'input': 'cover', 'page': n, 'topic_id': topic,
                          'week_offset': -1}
        resolved['previous_week'][topic] = index
    staged_base['total_original_pages'] = len(source)
    return staged_base, resolved, origins
