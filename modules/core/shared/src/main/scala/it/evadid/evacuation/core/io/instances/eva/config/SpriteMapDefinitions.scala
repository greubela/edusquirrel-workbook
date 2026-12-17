package it.evadid.evacuation.core.io.instances.eva.config

/** evacuationGrid's sprite map definitions, as the standalone application served them from `defs/` at https://evadid.it/eva2/.
  * Kept in the core so that saved scenarios can be decoded (and validated) without loading resources. */
object SpriteMapDefinitions {

  /** `defs/2022-04-15-NewDefaultTilemap.txt` */
  val default: String =
    """
//types= [t]ile, [s]ave, [p]erson
//format t: t <col> <row> <freeTop><freeTopLeft><freeLeft><freeBottomLeft><freeBottom><freeBottomRight><freeRight><freeTopRight> <name>
//format s: s <col> <row> <name>
//format p: p <col> <row> <name>

cols=9
rows=9

t 0 0 00001110 border_top_left
t 1 0 00111110 border_top
t 2 0 00111000 border_top_right

t 0 1 10001111 border_left
t 1 1 11111111 empty
t 2 1 11111000 border_right

t 0 2 10000011 border_bottom_left
t 1 2 11100011 border_bottom
t 2 2 11100000 border_bottom_right


t 3 0 11111011 corner_bottom_right
t 4 0 11100011 corner_bottom
t 5 0 11101111 corner_bottom_left

t 3 1 11111000 corner_right
t 4 1 00000000 closed
t 5 1 10001111 corner_left

t 3 2 11111110 corner_top_right
t 4 2 00111110 corner_top
t 5 2 10111111 corner_top_left


t 6 0 00001010 border_top_left_corner_bottom_left
t 7 0 00100010 border_top_corner_bottom
t 8 0 00101000 border_top_right_corner_bottom_left

t 6 1 10001000 border_left_corner_right
t 7 1 00000000 closed_single
t 8 1 10001000 corner_left_border_right

t 6 2 10000010 border_bottom_left_corner_top_right
t 7 2 00100010 border_bottom_corner_top
t 8 2 10100000 border_bottom_right_corner_top_left


s 0 3 save_top_left
s 1 3 save_top
s 2 3 save_top_right

s 0 4 save_left
s 1 4 save_big_center
s 2 4 save_right

s 0 5 save_bottom_left
s 1 5 save_bottom
s 2 5 save_bottom_right

s 0 6 save_22_top_left
s 1 6 save_22_top_right
s 0 7 save_22_bottom_left
s 1 7 save_22_bottom_right

s 2 6 save_single
s 2 7 save_empty

t 3 3 00001110 border_top_left_t_left
t 4 3 00001110 border_top_left_t_top
t 5 3 00001110 border_top_left_t_top_left

t 3 4 10000011 border_bottom_left_t_left
t 4 4 10000011 border_bottom_left_t_bottom
t 5 4 10000011 border_bottom_left_t_bottom_left

t 3 5 00111000 border_top_right_t_top_right
t 4 5 00111000 border_top_right_t_top
t 5 5 00111000 border_top_right_t_right

t 3 6 11100000 border_bottom_right_t_bottom_right
t 4 6 11100000 border_bottom_right_t_bottom
t 5 6 11100000 border_bottom_right_t_right


t 6 3 10111111 finish_top_left_left
t 7 3 10111111 finish_top_left_top

t 6 4 11101111 finish_bottom_left_bottom
t 7 4 11101111 finish_bottom_left_left

t 6 5 11111011 finish_bottom_right_bottom
t 7 6 11111011 finish_bottom_right_right

t 6 6 11111110 finish_top_right_top
t 7 6 11111110 finish_top_right_right


t 8 3 10111110 door_top
t 8 4 10101111 door_left
t 8 5 11101011 door_bottom
t 8 6 11111010 door_right

p 3 7 person_male
p 4 7 person_female
p 5 7 person_robot

o 0 8 arrow_right
o 1 8 arrow_left
o 2 8 arrow_top
o 3 8 arrow_bottom
o 4 8 arrow_top_left
o 5 8 arrow_bottom_right
o 6 8 arrow_bottom_left
o 7 8 arrow_top_right
"""

  /** `defs/2022-04-26-TopdownTilemap.txt` */
  val topdown: String =
    """//types= [t]ile, [s]ave, [p]erson, [a]nimation
//format t: t <col> <row> <Top><TopLeft><Left><BottomLeft><Bottom><BottomRight><Right><TopRight> <name>
//format s: s <col> <row> <name>
//format p: p <col> <row> <name> <direction> <framenr>
//format a: a <col> <row> <name> <direction> <framenr>

cols=7
rows=37

t 0 0 11111011 walltop_corner_bottomright
t 1 0 11100011 walltop_bottomflank
t 2 0 11101011 walltop_corner_both
t 3 0 11101111 walltop_corner_bottomleft
t 4 0 10001000 leftwall_rightwalltop
t 5 0 00001000 ushape_walltop_flipped
t 6 0 10001000 leftwalltop_rightwall

t 0 1 11111000 walltop_rightflank
t 1 1 00000000 walltop_filled
t 2 1 10001000 walltop_flank_both
t 3 1 10001111 walltop_leftflank
t 4 1 11100000 angle_rightcorner
t 5 1 10000000 ushape_walltop
t 6 1 10000011 angle_leftcorner

t 0 2 11111000 wall_rightflank
t 1 2 00000000 wall_filled
t 2 2 10001000 wall_flank_both
t 3 2 10001111 wall_leftflank
t 4 2 00000000 topleft_wallangle
t 5 2 00001000 passage
t 6 2 00000000 topright_wallangle

t 0 3 10001011 walltop_leftflank_rightbottomcorner
t 1 3 11101000 walltop_rightflank_leftbottomcorner
t 2 3 10001000 walltop_leftflank_righttopcorner
t 3 3 10001000 walltop_rightflank_lefttopcorner
t 4 3 00000000 doorleftangle
t 5 3 00000000 door_c
t 6 3 00000000 doorrightanle

t 0 4 00000000 window_curtain_o_left
t 1 4 00000000 window_curtain_o_right
t 2 4 00000000 window_curtain_c_left
t 3 4 00000000 window_curtain_c_right
t 4 4 00000000 pinboard
t 5 4 00000000 blackboard
t 6 4 00000000 map

t 0 5 00000000 window_left
t 1 5 00000000 window_right
t 2 5 00000000 window_single_a
t 3 5 00000000 window_single_b
t 4 5 00000000 door
t 5 5 00000000 whiteboard
t 6 5 00000000 poster

t 0 6 00000000 award_left
t 1 6 00000000 award_right
t 2 6 00000000 mirror
t 3 6 00000000 painting
t 4 6 00000000 picture
t 5 6 00000000 washbasin
t 6 6 00000000 fish

t 0 7 00000000 stove_upper_wall
t 1 7 00000000 ping-pong_table_upper_wall
t 2 7 00000000 bench_a_upper_wall
t 3 7 00000000 bench_b_upper_wall
t 4 7 00000000 bench_c_upper_wall
t 5 7 00000000 computer_table_upper_wall
t 6 7 00000000 speaker_upper_wall

t 0 8 00000000 stove_lower
t 1 8 00000000 ping-pong_table_lower
t 2 8 00000000 bench_a_lower
t 3 8 00000000 bench_b_lower
t 4 8 00000000 bench_c_lower
t 5 8 00000000 computer_table_lower
t 6 8 00000000 speaker_lower

t 0 9 00000000 stove_upper
t 1 9 00000000 ping-pong_table_upper
t 2 9 00000000 bench_a_upper
t 3 9 00000000 bench_b_upper
t 4 9 00000000 bench_c_upper
t 5 9 00000000 computer_table_upper
t 6 9 00000000 speaker_upper

t 0 10 00000000 blackboard_upper_wall
t 1 10 00000000 bookshelf_upper_wall
t 2 10 00000000 shelf_upper_wall
t 3 10 00000000 chest_upper_wall
t 4 10 00000000 locker_upper_wall
t 5 10 00000000 toilet_closed_upper_wall
t 6 10 00000000 toilet_open_upper_wall

t 0 11 00000000 blackboard_lower
t 1 11 00000000 bookshelf_lower
t 2 11 00000000 shelf_lower
t 3 11 00000000 chest_lower
t 4 11 00000000 locker_lower
t 5 11 00000000 toilet_closed_lower
t 6 11 00000000 toilet_open_lower

t 0 12 00000000 blackboard_upper
t 1 12 00000000 bookshelf_upper
t 2 12 00000000 shelf_upper
t 3 12 00000000 chest_upper
t 4 12 00000000 locker_upper
t 5 12 00000000 toilet_closed_upper
t 6 12 00000000 toilet_open_upper

t 0 13 00000000 blackboard_wallback
t 1 13 00000000 boockshelf_wallback
t 2 13 00000000 shelf_wallback
t 3 13 00000000 chest_wallback
t 4 13 00000000 locker_wallback
t 5 13 00000000 toilet_closed_wallback
t 6 13 00000000 toilet_open_wallback

t 0 14 00000000 blackboard_inroom
t 1 14 00000000 bookshelf_inroom
t 2 14 00000000 shelf_inroom
t 3 14 00000000 chest_inroom
t 4 14 00000000 locker_inroom
t 5 14 00000000 speaker_inroom
t 6 14 00000000 musical_instrument_inroom

s 0 15 topleft
s 1 15 top
s 2 15 topright
t 3 15 00000000 bin
t 4 15 00000000 locker_single_right
t 5 15 00000000 speaker_small
t 6 15 00000000 chair_table_distance

s 0 16 left
s 1 16 middle_largesafe
s 2 16 right
t 3 16 00000000 plant_a
t 4 16 00000000 locker_single_left
t 5 16 00000000 fronttable_a
t 6 16 00000000 table_chair_distance

s 0 17 bottomleft
s 1 17 bottom
s 2 17 bottomright
t 3 17 00000000 plant_b
t 4 17 00000000 fronttable_chair_back
t 5 17 00000000 fronttable_b
t 6 17 00000000 chair_table_close

s 0 18 topleft_small
s 1 18 topright_small
s 2 18 singlesafetile
t 3 18 00000000 plant_c
t 4 18 00000000 fronttable_chair
t 5 18 00000000 fronttable_c
t 6 18 00000000 table_chair_close

s 0 19 bottomleft_small
s 1 19 bottomright_small
s 2 19 singleempty
t 3 19 00000000 chair_right
t 4 19 00000000 chair_left
t 5 19 00000000 chair_front
t 6 19 00000000 chair_back

t 0 20 11111111 tile_indoors_a
t 1 20 11111111 tile_indoors_b
t 2 20 11111111 tile_indoors_c
t 3 20 11111111 tile_indoors_d
t 4 20 11111111 tile_outdoors_a
t 5 20 11111111 tile_outdoors_b
t 6 20 11111111 tile_outdoors_c

p 0 21 person_1 down 1
p 1 21 person_2 down 1
p 2 21 person_3 down 1
p 3 21 person_4 down 1
p 4 21 person_5 down 1
p 5 21 person_6 down 1
p 6 21 person_7 down 1

a 0 22 person_1 down 2
a 1 22 person_2 down 2
a 2 22 person_3 down 2
a 3 22 person_4 down 2
a 4 22 person_5 down 2
a 5 22 person_6 down 2
a 6 22 person_7 down 2

a 0 23 person_1 down 3
a 1 23 person_2 down 3
a 2 23 person_3 down 3
a 3 23 person_4 down 3
a 4 23 person_5 down 3
a 5 23 person_6 down 3
a 6 23 person_7 down 3

a 0 24 person_1 down 4
a 1 24 person_2 down 4
a 2 24 person_3 down 4
a 3 24 person_4 down 4
a 4 24 person_5 down 4
a 5 24 person_6 down 4
a 6 24 person_7 down 4

a 0 25 person_1 left 1
a 1 25 person_2 left 1
a 2 25 person_3 left 1
a 3 25 person_4 left 1
a 4 25 person_5 left 1
a 5 25 person_6 left 1
a 6 25 person_7 left 1

a 0 26 person_1 left 2
a 1 26 person_2 left 2
a 2 26 person_3 left 2
a 3 26 person_4 left 2
a 4 26 person_5 left 2
a 5 26 person_6 left 2
a 6 26 person_7 left 2

a 0 27 person_1 left 3
a 1 27 person_2 left 3
a 2 27 person_3 left 3
a 3 27 person_4 left 3
a 4 27 person_5 left 3
a 5 27 person_6 left 3
a 6 27 person_7 left 3

a 0 28 person_1 left 4
a 1 28 person_2 left 4
a 2 28 person_3 left 4
a 3 28 person_4 left 4
a 4 28 person_5 left 4
a 5 28 person_6 left 4
a 6 28 person_7 left 4

a 0 29 person_1 up 1
a 1 29 person_2 up 1
a 2 29 person_3 up 1
a 3 29 person_4 up 1
a 4 29 person_5 up 1
a 5 29 person_6 up 1
a 6 29 person_7 up 1

a 0 30 person_1 up 2
a 1 30 person_2 up 2
a 2 30 person_3 up 2
a 3 30 person_4 up 2
a 4 30 person_5 up 2
a 5 30 person_6 up 2
a 6 30 person_7 up 2

a 0 31 person_1 up 3
a 1 31 person_2 up 3
a 2 31 person_3 up 3
a 3 31 person_4 up 3
a 4 31 person_5 up 3
a 5 31 person_6 up 3
a 6 31 person_7 up 3

a 0 32 person_1 up 4
a 1 32 person_2 up 4
a 2 32 person_3 up 4
a 3 32 person_4 up 4
a 4 32 person_5 up 4
a 5 32 person_6 up 4
a 6 32 person_7 up 4

a 0 33 person_1 right 1
a 1 33 person_2 right 1
a 2 33 person_3 right 1
a 3 33 person_4 right 1
a 4 33 person_5 right 1
a 5 33 person_6 right 1
a 6 33 person_7 right 1

a 0 34 person_1 right 2
a 1 34 person_2 right 2
a 2 34 person_3 right 2
a 3 34 person_4 right 2
a 4 34 person_5 right 2
a 5 34 person_6 right 2
a 6 34 person_7 right 2

a 0 35 person_1 right 3
a 1 35 person_2 right 3
a 2 35 person_3 right 3
a 3 35 person_4 right 3
a 4 35 person_5 right 3
a 5 35 person_6 right 3
a 6 35 person_7 right 3

a 0 36 person_1 right 4
a 1 36 person_2 right 4
a 2 36 person_3 right 4
a 3 36 person_4 right 4
a 4 36 person_5 right 4
a 5 36 person_6 right 4
a 6 36 person_7 right 4 """

}
